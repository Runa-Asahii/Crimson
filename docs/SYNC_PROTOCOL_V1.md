# Crimson (Bar Route) Sync Protocol v1

> **设计目标**：Android 与 Windows 在同一私有 Wi-Fi 下，**无中心服务器、零云端中转、零明文密钥暴露**，同时支持**手动三模式同步**与**配对后可开关的实时自动增量同步**。

## 1. 网络发现（UDP LAN Beacon）

- **端口**：`UDP 47291`（监听 `0.0.0.0:47291`，开启 `SO_REUSEADDR` / `SO_BROADCAST`）。
- **广播策略**：当本机开启「允许同 Wi-Fi 设备发现与同步」或正在打开同步页时，每 `3s` 向本机活跃私有子网广播地址及 `255.255.255.255:47291` 发送一条 JSON 信标（严格 ≤ 512 字节）：
  ```json
  {
    "proto": "barroute-sync-v1",
    "deviceId": "550e8400-e29b-41d4-a716-446655440000",
    "deviceName": "My-Windows-PC",
    "platform": "windows",
    "httpPort": 47292,
    "appVersion": "1.3.3",
    "pairable": true,
    "timestamp": 1797600000000
  }
  ```
- **兜底机制**：支持手动输入对端 `IP:Port`（应对路由器开启 AP 隔离或 Windows 防火墙拦截 UDP 广播的场景）；Windows 端首次开启同步服务时，提示用户允许 Windows Defender 防火墙放行私有网络端口 `47291/UDP` 与 `47292/TCP`。

## 2. 配对与端到端加密（P-256 ECDH + 6 位 PIN + AES-256-GCM）

> [!WARNING]
> **严格局域网安全边界**：服务端与客户端在建立任何连接前，必须校验对端 IP 属于私有局域网或回环地址（RFC1918 `10/8`, `172.16/12`, `192.168/16`、RFC6598 `100.64/10`、`127/8`、`::1`、`fc00::/7`、`fe80::/10`），**直接拒绝任何公网来源 IP**。

1. **首次配对流程**（一次性 6 位数字 PIN，5 分钟过期，单 IP 限流 5 次/分钟）：
   - **Step 1**：被配对端（Host）点击「展示配对码」，生成 6 位随机 PIN，界面显示「本机局域网 IP:47292 + 6 位配对码 + 二维码」。
   - **Step 2**：发起端（Client）生成临时 P-256 密钥对 `(cPriv, cPub)`，发送 `POST /sync/v1/pair/init`：
     `{ "deviceId", "deviceName", "platform", "clientPubKeyB64" }`
   - **Step 3**：Host 生成临时 P-256 密钥对 `(sPriv, sPub)` 与 16B 随机 `salt`，返回 `{ "challengeId", "serverPubKeyB64", "saltB64" }`。
   - **Step 4**：双方计算共享密钥 `shared = ECDH(priv, peerPub)`，派生配对验证密钥 `pairKey = HKDF-SHA256(ikm = shared, salt = salt, info = "barroute-pair-v1:" + pin)`，并用 `HMAC-SHA256(pairKey, "confirm:" + clientDeviceId + ":" + challengeId)` 互证 PIN。
   - **Step 5**：Client 发送 `POST /sync/v1/pair/confirm`（携带 `challengeId` + `clientProofB64`），Host 校验通过后派生长期 32 字节设备密钥 `pairSecret = HKDF-SHA256(ikm = pairKey, salt = salt, info = "barroute-secret-v1")`，返回 `serverProofB64` 与 Host 元信息。双方分别将 `pairSecret` 使用 **Android KeyStore** / **Windows DPAPI** 加密存入 `paired_devices` 表。
   - **安全性保证与已知限制**：PIN 从未明文在 Wi-Fi 上传输，被动抓包者无法窃取 PIN 或 `pairSecret`。但 v1 配对基于未认证临时 ECDH + 6 位 PIN 派生证明，若同一局域网存在**主动中间人（MITM）**拦截 `pair/init`，可在单次配对内离线穷举 6 位 PIN；请在可信家庭/私有 Wi-Fi 下配对（后续同步协议 v2 计划升级为 SPAKE2/CPace 或高熵扫码密钥）。

2. **已配对请求鉴权与载荷加密**：
   - **请求头鉴权**（所有非 `/hello`、`/pair/*` 接口必需）：
     - `X-BarRoute-Device: <senderDeviceId>`
     - `X-BarRoute-Timestamp: <epochMs>`（允许 ±120s 时钟偏差，超时拒绝）
     - `X-BarRoute-Nonce: <16B hex>`（服务端 LRU 去重 5 分钟，防重放攻击）
     - `X-BarRoute-Sig: HMAC-SHA256(pairSecret, METHOD + "\n" + PATH_WITH_QUERY + "\n" + TIMESTAMP + "\n" + NONCE + "\n" + SHA256_HEX(rawBody))`
   - **传输加密信封（AES-256-GCM）**：
     - 所有 `/sync/v1/pull` 响应、`/sync/v1/push` 请求体及 `/sync/v1/file` 二进制流均使用 `pairSecret` 派生单次密钥（随机 12B IV + AES-256-GCM，AAD 绑定 `deviceId + path + timestamp`）封装为 `{ "iv": "<b64>", "ct": "<b64>" }`（文件流采用前置 12B IV + GCM 密文流），**确保聊天正文、角色卡、以及用户可选同步的 API 密钥在 Wi-Fi 上全程密文传输**！

## 3. 同步 HTTP + WebSocket API 契约（默认端口 `TCP 47292`）

| 端点 | 方法 | 作用 |
| :--- | :--- | :--- |
| `/sync/v1/hello` | `GET` | 无鉴权获取设备基本信息（`deviceId`, `deviceName`, `platform`, `appVersion`, `proto`, `pairable`） |
| `/sync/v1/pair/init` | `POST` | 启动 P-256 ECDH 配对挑战 |
| `/sync/v1/pair/confirm` | `POST` | 验证 PIN 派生证明并持久化 `paired_devices` |
| `/sync/v1/manifest?since=<ms>` | `GET` | 返回各表条目摘要 `{ table: [{ id, updatedAt, deletedAt, hash }] }`、文件清单 `[{ relPath, size, sha256 }]`、`prefsMeta` 与 `isGenerating` 状态 |
| `/sync/v1/pull` | `POST` | 按需批量拉取指定 `{ entities: { table: [id...] }, includePrefs, includeKeys }`（返回 AES-GCM 加密包；`keys` 仅在双方均允许且明确请求时包含） |
| `/sync/v1/push` | `POST` | 推送变更实体/墓碑/可选偏好与密钥，附带 `mode: "MERGE" \| "REPLACE_REMOTE"`；若对端正在生成回复，返回 **HTTP `409 Conflict`**（`{ "code": "GENERATION_IN_PROGRESS" }`） |
| `/sync/v1/file?path=<relPath>` | `GET` / `PUT` | 缺失二进制文件（`media/`、`assets/`、`extensions/`）加密流式收发，单文件上限 64MB，校验 `X-Plain-SHA256` |
| `/sync/v1/events` | `WS` | 鉴权 WebSocket 长连接：实时广播增量变更通知，驱动同 Wi-Fi 自动实时增量同步 |

## 4. 冲突合并算法与边界规则（双端完全对称实现）

1. **通用记录 LWW + Tombstone 规则**：
   - 对于任意 `(table, id)`：
     - 比较 `localTs = max(local.updatedAt, localTombstone.deletedAt)` 与 `remoteTs = max(remote.updatedAt, remoteTombstone.deletedAt)`。
     - 时间戳较大者胜出；若时间戳完全相等，按 `contentHash` 字典序确定性平局裁决（保证双端最终收敛到 100% 相同状态）。
     - 若删除墓碑胜出，执行本地删除并保留墓碑；若非删除记录胜出且本地原有墓碑较旧，则清除旧墓碑并写入记录。
2. **对话树（`MessageNode` + `ChatSession`）无损合并规则**：
   - `MessageNode` 按 `id` 并集合并（永不丢失另一端新聊出的分支或 Swipe），同一 `id` 按 `updatedAt` LWW 合并编辑内容/译文/隐藏状态。
   - `ChatSession` 按 `updatedAt` LWW 合并标题、作者注释、摘要、置顶、`translations`（`translations` map 做键级并集保留双端译文！）、`loreState`。
   - 合并后检查 `activeLeafNodeId` 是否存在于合并后的 `nodes` 中，若不存在则自动回退到 `TreeTraversal.latest`。
3. **API 密钥与偏好合并安全规则**：
   - 当 `syncIncludeKeys == false`（默认）：合并 `ConnectionProfile` / `ImageProviderProfile` / `TtsConfig` 时，**保留接收端本地已有的 `encryptedApiKey` 与 `extraHeaders`**，仅更新 URL、模型名、采样/超时配置，绝不把本地已配好的 Key 覆盖成 `null`！
   - 当 `syncIncludeKeys == true`：发送端临时解密为明文 `keys` map 放入 AES-256-GCM 加密信封，接收端收到后立即用本机 KeyStore / DPAPI 重新加密落库。
   - 当 `syncIncludePrefs == true`：同步排版、主题、8 大扩展配置、`extensionSettingsJson` 与 `installedExtensions`（含扩展目录文件拉取），保留本机独有的 11 项偏好字段（`syncDeviceId`、`syncDeviceName`、`syncServerEnabled`、`syncPort`、`ready`、`notificationAsked`、`ctrlEnter`、`autoCheckAppUpdates`、`ignoredUpdateVersion`、`lastUpdateCheckAt`、`lastNotifiedUpdateVersion`）不被对方覆盖！
4. **实时自动增量同步工作流（WebSocket）**：
   - 已配对设备开启「实时自动增量同步」后，发起端（或双方中 `deviceId` 字典序较小的一方优先主动发起连接，避免双边重复建连）维持到对端 `/sync/v1/events` 的 WebSocket 长连接（20s Ping/Pong，断线指数退避 2s → 4s → 8s → 30s 重连）。
   - 本地任何仓库或偏好变更（且非来自 `SYNC_REMOTE` 写入）在 **500ms 防抖** 后发送 `{ "type": "delta", "originDeviceId", "tables": [...], "maxUpdatedAt": ... }`；**流式生成期间禁止发送中途 token，仅在一条回复生成结束落库后发送一次**。
   - 对端收到 `delta` 后：若当前正在生成回复，标记 `pendingAutoSync = true` 待生成完毕后执行；否则立即执行轻量增量 `manifest?since=lastSyncAt` → 差异文件传输 → 双向 `MERGE` → 更新 `lastSyncAt`。
   - **防死循环保证**：由同步引擎落库的变更标记 `SyncOrigin::Remote`，绝不再次触发本地 `delta` 广播。

---

