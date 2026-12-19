use crate::*;
use std::{path::{Path,PathBuf},sync::atomic::{AtomicBool,Ordering},time::{Duration,Instant}};
use tauri::Emitter;

pub const REPO:&str="Runa-Asahii/Crimson";
pub const LATEST_URL:&str="https://api.github.com/repos/Runa-Asahii/Crimson/releases/latest";
pub const MAX_DOWNLOAD:u64=256*1024*1024;
pub const DAY_MS:i64=24*60*60*1000;
static DOWNLOADING:AtomicBool=AtomicBool::new(false);
static VERIFIED:parking_lot::Mutex<Option<Verified>>=parking_lot::Mutex::new(None);

#[derive(Clone,Debug)]
struct Verified{version:String,verified_path:PathBuf,sha256:String,is_portable:bool}
struct DownloadLock;
impl Drop for DownloadLock{fn drop(&mut self){DOWNLOADING.store(false,Ordering::SeqCst);}}

pub fn current_version()->&'static str{env!("CARGO_PKG_VERSION")}
pub fn user_agent()->String{format!("crimson/{} (+https://github.com/{REPO})",current_version())}

/// 解析稳定版 SemVer（允许 v/V 前缀）；含 - 预发布或 + 构建元数据、非三段纯数字一律返回 None。
pub fn parse_semver(raw:&str)->Option<[u64;3]>{
 let t=raw.trim();
 let t=t.strip_prefix('v').or_else(||t.strip_prefix('V')).unwrap_or(t);
 if t.is_empty()||t.contains('-')||t.contains('+'){return None}
 let parts:Vec<&str>=t.split('.').collect();
 if parts.len()!=3{return None}
 let mut out=[0u64;3];
 for (i,p) in parts.iter().enumerate(){
  if p.is_empty()||!p.bytes().all(|b|b.is_ascii_digit())||(p.len()>1&&p.starts_with('0')){return None}
  out[i]=p.parse().ok()?;
 }
 Some(out)
}
pub fn is_newer(latest:&str,current:&str)->bool{match (parse_semver(latest),parse_semver(current)){(Some(a),Some(b))=>a>b,_=>false}}

/// 启动自动检查节流：距上次检查不足 24 小时则跳过；时钟回拨视为已到期。
pub fn auto_check_due(enabled:bool,last:i64,now_ms:i64)->bool{enabled&&(last<=0||now_ms<last||now_ms-last>=DAY_MS)}
/// 是否应向用户提示：存在新版本且（手动检查 或 未被忽略）。
pub fn should_prompt(available:bool,latest:&str,ignored:&str,manual:bool)->bool{available&&(manual||ignored.trim().trim_start_matches(['v','V'])!=latest.trim().trim_start_matches(['v','V']))}

fn port_ok(u:&url::Url)->bool{u.port().map_or(true,|p|p==443)}
pub fn api_hop_ok(u:&url::Url)->bool{u.scheme()=="https"&&port_ok(u)&&u.host_str().is_some_and(|h|h.eq_ignore_ascii_case("api.github.com"))}
pub fn download_hop_ok(hop:usize,u:&url::Url)->bool{
 if u.scheme()!="https"||!port_ok(u){return false}
 let host=u.host_str().unwrap_or("").to_ascii_lowercase();
 if hop==0{host=="github.com"&&u.path().starts_with(&format!("/{REPO}/releases/download/"))}
 else{matches!(host.as_str(),"objects.githubusercontent.com"|"release-assets.githubusercontent.com"|"github.com")&&(host!="github.com"||u.path().starts_with(&format!("/{REPO}/releases/download/")))}
}

pub fn is_portable()->bool{std::env::current_exe().ok().and_then(|p|p.parent().map(|d|d.join("portable.flag").exists())).unwrap_or(false)}

#[derive(Clone,Debug,Default)]
pub struct Asset{pub name:String,pub url:String,pub size:u64}
#[derive(Clone,Debug,Default)]
pub struct ReleaseInfo{pub version:String,pub tag:String,pub notes:String,pub published_at:String,pub html_url:String,pub asset:Option<Asset>,pub sums:Option<Asset>}

fn asset_of(a:&V)->Asset{Asset{name:s(&a["name"]).to_owned(),url:s(&a["browser_download_url"]).to_owned(),size:num(&a["size"],0).max(0) as u64}}
pub fn pick_windows_asset(assets:&[V],portable:bool)->Option<Asset>{
 if portable{return assets.iter().map(asset_of).find(|a|a.name.to_ascii_lowercase().ends_with("-windows-x64-portable.zip"))}
 assets.iter().map(asset_of).find(|a|a.name.to_ascii_lowercase().ends_with("-windows-x64-setup.exe"))
  .or_else(||assets.iter().map(asset_of).find(|a|a.name.to_ascii_lowercase().ends_with("_x64-setup.exe")))
}
/// 解析 latest Release JSON；draft / prerelease / 含 - 的 tag 视为无可用稳定更新（返回 Ok(None)）。
pub fn parse_release(bytes:&[u8],portable:bool)->Result<Option<ReleaseInfo>>{
 let v:V=serde_json::from_slice(bytes).context("Release 信息格式错误")?;
 if b(&v["draft"])||b(&v["prerelease"]){return Ok(None)}
 let tag=s(&v["tag_name"]).trim().to_owned();
 if tag.contains('-'){return Ok(None)}
 let Some(ver)=parse_semver(&tag) else{return Ok(None)};
 let assets=list(&v["assets"]);
 Ok(Some(ReleaseInfo{
  version:format!("{}.{}.{}",ver[0],ver[1],ver[2]),tag:tag.clone(),
  notes:s(&v["body"]).chars().take(20000).collect(),published_at:s(&v["published_at"]).to_owned(),
  html_url:format!("https://github.com/{REPO}/releases"),
  asset:pick_windows_asset(assets,portable),
  sums:assets.iter().map(asset_of).find(|a|a.name=="SHA256SUMS.txt"),
 }))
}
/// 解析 SHA256SUMS.txt：兼容 "<hex>  <name>"、"<hex> *<name>"、大小写 hex 与 ./ 前缀；遇到同名重复条目一律 fail-closed 返回 None。
pub fn parse_sha256sums(text:&str,target:&str)->Option<String>{
 let mut found:Option<String>=None;
 for line in text.trim_start_matches('\u{feff}').lines(){
  let line=line.trim_end_matches('\r').trim();
  if line.len()<66||!line.is_char_boundary(64){continue}
  let (hash,rest)=line.split_at(64);
  if !hash.bytes().all(|b|b.is_ascii_hexdigit()){continue}
  if !rest.starts_with(' ')&&!rest.starts_with('\t'){continue}
  let mut name=rest.trim_start();
  if let Some(n)=name.strip_prefix('*'){name=n}
  while let Some(n)=name.strip_prefix("./"){name=n}
  if name==target{
   if found.is_some(){return None}
   found=Some(hash.to_ascii_lowercase());
  }
 }
 found
}
pub fn temp_dir()->PathBuf{std::env::temp_dir().join("crimson-update")}
fn safe_name(name:&str)->Result<String>{ensure!(!name.is_empty()&&name.len()<200&&!name.contains(['/','\\',':'])&&name!=".."&&!name.contains(".."),"更新资产名称无效");Ok(name.to_owned())}

/// 校验已下载文件：期望哈希缺失或不匹配时立即删除文件并报错。
pub fn verify_file(path:&Path,expected:Option<&str>)->Result<String>{
 use sha2::Digest;
 use std::io::Read;
 let outcome:Result<String>=(||{
  let expected=expected.map(|e|e.trim().to_ascii_lowercase()).filter(|e|e.len()==64&&e.bytes().all(|b|b.is_ascii_hexdigit())).context("Release 未提供该文件的 SHA-256 校验值，已拒绝安装")?;
  let mut file=std::io::BufReader::new(fs::File::open(path)?);
  let mut hasher=sha2::Sha256::new();
  let mut buf=[0u8;65536];
  loop{let n=file.read(&mut buf)?;if n==0{break}hasher.update(&buf[..n]);}
  let actual=hex::encode(hasher.finalize());
  ensure!(actual==expected,"SHA-256 校验失败，文件可能已被篡改，已删除下载内容");
  Ok(actual)
 })();
 if outcome.is_err(){let _=fs::remove_file(path);}
 outcome
}

fn api_headers()->Vec<(String,String)>{vec![("User-Agent".into(),user_agent()),("Accept".into(),"application/vnd.github+json".into()),("X-GitHub-Api-Version".into(),"2022-11-28".into())]}
fn download_headers()->Vec<(String,String)>{vec![("User-Agent".into(),user_agent()),("Accept".into(),"application/octet-stream".into())]}
fn header_refs(h:&[(String,String)])->Vec<(&str,&str)>{h.iter().map(|(a,b)|(a.as_str(),b.as_str())).collect()}

pub async fn fetch_latest(portable:bool)->Result<Option<ReleaseInfo>>{
 let h=api_headers();
 let bytes=crate::network::security::public_fetch_guarded(LATEST_URL,1024*1024,&header_refs(&h),&|u|api_hop_ok(u)).await?;
 parse_release(&bytes,portable)
}
async fn fetch_sums(info:&ReleaseInfo)->Result<String>{
 let sums=info.sums.as_ref().context("Release 缺少 SHA256SUMS.txt，已拒绝下载安装")?;
 let hop=std::sync::atomic::AtomicUsize::new(0);
 let h=download_headers();
 let bytes=crate::network::security::public_fetch_guarded(&sums.url,64*1024,&header_refs(&h),&|u|{let i=hop.fetch_add(1,Ordering::SeqCst);download_hop_ok(i,u)}).await?;
 Ok(String::from_utf8_lossy(&bytes).into_owned())
}

fn info_json(info:Option<&ReleaseInfo>,portable:bool,prefs:&V,manual:bool,skipped:bool)->V{
 let current=current_version();
 let latest=info.map(|i|i.version.clone()).unwrap_or_default();
 let available=info.is_some_and(|i|i.asset.is_some()&&is_newer(&i.version,current));
 let ignored=s(&prefs["ignoredUpdateVersion"]).to_owned();
 json!({
  "currentVersion":current,"latestVersion":latest,"available":available,"ignored":!ignored.is_empty()&&ignored.trim_start_matches(['v','V'])==latest,
  "prompt":should_prompt(available,&latest,&ignored,manual),"manual":manual,"skipped":skipped,"portable":portable,
  "notes":info.map(|i|i.notes.clone()).unwrap_or_default(),"publishedAt":info.map(|i|i.published_at.clone()).unwrap_or_default(),
  "releaseUrl":format!("https://github.com/{REPO}/releases"),
  "assetName":info.and_then(|i|i.asset.as_ref()).map(|a|a.name.clone()).unwrap_or_default(),
  "assetSize":info.and_then(|i|i.asset.as_ref()).map(|a|a.size).unwrap_or(0),
  "hasChecksums":info.is_some_and(|i|i.sums.is_some()),
  "autoCheckAppUpdates":b(&prefs["autoCheckAppUpdates"]),
 })
}

pub async fn check(store:&db::Store,manual:bool)->Result<V>{
 let portable=is_portable();
 let prefs=store.data()["prefs"].clone();
 if !manual&&!auto_check_due(b(&prefs["autoCheckAppUpdates"]),num(&prefs["lastUpdateCheckAt"],0),now()){
  return Ok(info_json(None,portable,&prefs,manual,true));
 }
 let fetched=fetch_latest(portable).await;
 if fetched.is_ok()||manual{
  let stamp=now();
  store.edit(|d|{d["prefs"]["lastUpdateCheckAt"]=json!(stamp);Ok(())})?;
 }
 let info=fetched?;
 let prefs=store.data()["prefs"].clone();
 Ok(info_json(info.as_ref(),portable,&prefs,manual,false))
}

pub async fn download(app:&tauri::AppHandle)->Result<V>{
 if DOWNLOADING.swap(true,Ordering::SeqCst){bail!("已有更新正在下载，请稍候")}
 let _lock=DownloadLock;
 *VERIFIED.lock()=None;
 let portable=is_portable();
 let base=temp_dir();
 if base.exists(){let _=fs::remove_dir_all(&base);}
 let dir=base.join(uid());
 fs::create_dir_all(&dir)?;
 let info=fetch_latest(portable).await?.context("没有可用的正式版本")?;
 ensure!(is_newer(&info.version,current_version()),"当前已是最新版本");
 let asset=info.asset.clone().context("Release 中没有适用于当前 Windows 运行模式的安装包")?;
 let name=safe_name(&asset.name)?;
 ensure!(info.sums.is_some(),"Release 缺少 SHA256SUMS.txt，已拒绝下载安装");
 let sums=fetch_sums(&info).await?;
 let expected=parse_sha256sums(&sums,&name).context("SHA256SUMS.txt 中未找到该文件的唯一校验值，已拒绝下载安装")?;
 let dest=dir.join(&name);
 let _=app.emit("update-progress",json!({"phase":"downloading","received":0,"total":asset.size,"percent":0}));
 let hop=std::sync::atomic::AtomicUsize::new(0);
 let h=download_headers();
 let mut last:Option<Instant>=None;
 let version=info.version.clone();
 let result=crate::network::security::public_download_guarded_to_file(&asset.url,&dest,MAX_DOWNLOAD,&header_refs(&h),&|u|{let i=hop.fetch_add(1,Ordering::SeqCst);download_hop_ok(i,u)},|done,total|{
  let total=total.or(if asset.size>0{Some(asset.size)}else{None});
  if last.is_none_or(|t|t.elapsed()>=Duration::from_millis(150))||total==Some(done){
   last=Some(Instant::now());
   let percent=total.filter(|t|*t>0).map(|t|(done*100/t).min(100)).unwrap_or(0);
   let _=app.emit("update-progress",json!({"phase":"downloading","received":done,"total":total,"percent":percent}));
  }
 }).await;
 let (size,digest)=match result{Ok(v)=>v,Err(e)=>{let _=fs::remove_dir_all(&dir);return Err(e)}};
 let _=app.emit("update-progress",json!({"phase":"verifying","received":size,"total":size,"percent":100}));
 if digest!=expected{
  let _=fs::remove_dir_all(&dir);
  let _=app.emit("update-progress",json!({"phase":"failed","received":size,"total":size,"percent":100}));
  bail!("SHA-256 校验失败，文件可能已被篡改，已删除下载内容");
 }
 *VERIFIED.lock()=Some(Verified{version:version.clone(),verified_path:dest,sha256:digest.clone(),is_portable:portable});
 let _=app.emit("update-progress",json!({"phase":"verified","received":size,"total":size,"percent":100}));
 Ok(json!({"version":version,"size":size,"sha256":digest,"portable":portable,"verified":true}))
}

/// 仅启动内存态中已通过 SHA-256 校验的文件，并在拉起前二次校验防 TOCTOU 替换；不接受前端传入路径。
pub fn install()->Result<V>{
 ensure!(!DOWNLOADING.load(Ordering::SeqCst),"更新正在下载，请稍候");
 let v=VERIFIED.lock().clone().context("没有已通过 SHA-256 校验的更新包，请先下载")?;
 ensure!(v.verified_path.is_file(),"已校验的更新包不存在，请重新下载");
 if let Err(e)=verify_file(&v.verified_path,Some(&v.sha256)){
  *VERIFIED.lock()=None;
  return Err(e);
 }
 if v.is_portable{
  let shown=v.verified_path.to_string_lossy();
  ensure!(!shown.contains('"'),"路径包含非法引号，无法定位文件");
  use std::os::windows::process::CommandExt;
  std::process::Command::new("explorer.exe").raw_arg(format!("/select,\"{shown}\"")).spawn().context("无法打开文件夹")?;
 }else{
  std::process::Command::new(&v.verified_path).spawn().context("无法启动安装程序")?;
 }
 Ok(json!({"version":v.version,"portable":v.is_portable,"launched":true}))
}

pub async fn command(app:&tauri::AppHandle,store:&db::Store,op:&str,v:&V)->Result<V>{
 match op{
  "update.check"=>check(store,b(&v["manual"])).await,
  "update.download"=>download(app).await,
  "update.install"=>install(),
  "update.status"=>{let p=store.data()["prefs"].clone();Ok(json!({"currentVersion":current_version(),"portable":is_portable(),"autoCheckAppUpdates":b(&p["autoCheckAppUpdates"]),"ignoredUpdateVersion":s(&p["ignoredUpdateVersion"]),"lastUpdateCheckAt":num(&p["lastUpdateCheckAt"],0),"verified":VERIFIED.lock().as_ref().map(|v|v.version.clone())}))},
  _=>bail!("未知操作"),
 }
}

#[cfg(test)]
mod tests{
 use super::*;
 static TEST_VERIFIED_LOCK:std::sync::Mutex<()>=std::sync::Mutex::new(());
 #[test] fn semver_and_prerelease(){
  assert!(is_newer("v1.3.3","1.3.2"));
  assert!(is_newer("1.10.0","1.9.9"));
  assert!(is_newer("2.0.0","1.99.99"));
  assert!(!is_newer("1.3.2","1.3.2"));
  assert!(!is_newer("v1.3.2","1.3.3"));
  assert!(!is_newer("1.4.0-beta.1","1.3.2"));
  assert!(!is_newer("1.4","1.3.2"));
  assert!(!is_newer("1.3.2+build","1.3.1"));
  assert!(!is_newer("01.4.0","1.3.2"));
  assert_eq!(parse_semver("V1.3.2"),Some([1,3,2]));
 }
 #[test] fn release_filters_draft_prerelease_and_picks_assets(){
  let mk=|extra:&str|format!(r#"{{"tag_name":"v1.4.0","body":"notes","assets":[{{"name":"crimson-v1.4.0-windows-x64-setup.exe","browser_download_url":"https://github.com/Runa-Asahii/Crimson/releases/download/v1.4.0/crimson-v1.4.0-windows-x64-setup.exe","size":10}},{{"name":"crimson-v1.4.0-windows-x64-portable.zip","browser_download_url":"https://github.com/Runa-Asahii/Crimson/releases/download/v1.4.0/p.zip","size":11}},{{"name":"crimson-v1.4.0-android-universal.apk","browser_download_url":"x","size":12}},{{"name":"SHA256SUMS.txt","browser_download_url":"s","size":1}}]{extra}}}"#);
  let r=parse_release(mk(r#","draft":false,"prerelease":false"#).as_bytes(),false).unwrap().unwrap();
  assert_eq!(r.version,"1.4.0");assert_eq!(r.asset.unwrap().name,"crimson-v1.4.0-windows-x64-setup.exe");assert!(r.sums.is_some());
  let p=parse_release(mk("").as_bytes(),true).unwrap().unwrap();
  assert_eq!(p.asset.unwrap().name,"crimson-v1.4.0-windows-x64-portable.zip");
  assert!(parse_release(mk(r#","prerelease":true"#).as_bytes(),false).unwrap().is_none());
  assert!(parse_release(mk(r#","draft":true"#).as_bytes(),false).unwrap().is_none());
  assert!(parse_release(br#"{"tag_name":"v1.5.0-rc.1","assets":[]}"#,false).unwrap().is_none());
  let legacy=br#"{"tag_name":"1.4.0","assets":[{"name":"Crimson_1.4.0_x64-setup.exe","browser_download_url":"u","size":1}]}"#;
  assert_eq!(parse_release(legacy,false).unwrap().unwrap().asset.unwrap().name,"Crimson_1.4.0_x64-setup.exe");
 }
 #[test] fn throttle_and_ignored(){
  let day=DAY_MS;
  assert!(!auto_check_due(false,0,day*3));
  assert!(auto_check_due(true,0,day*3));
  assert!(!auto_check_due(true,1000,1000+day-1));
  assert!(auto_check_due(true,1000,1000+day));
  assert!(auto_check_due(true,day*5,10));
  assert!(should_prompt(true,"1.4.0","",false));
  assert!(!should_prompt(true,"1.4.0","1.4.0",false));
  assert!(!should_prompt(true,"1.4.0","v1.4.0",false));
  assert!(should_prompt(true,"1.4.0","1.4.0",true));
  assert!(should_prompt(true,"1.5.0","1.4.0",false));
  assert!(!should_prompt(false,"1.5.0","",true));
 }
 #[test] fn sha256sums_formats(){
  let h="a".repeat(64);let u="B".repeat(64);
  let text=format!("{h}  crimson-v1.4.0-windows-x64-setup.exe\r\n{u} *./crimson-v1.4.0-windows-x64-portable.zip\n{}  ./SHA256SUMS-other\n# comment\nshort  x\n","c".repeat(64));
  assert_eq!(parse_sha256sums(&text,"crimson-v1.4.0-windows-x64-setup.exe"),Some(h.clone()));
  assert_eq!(parse_sha256sums(&text,"crimson-v1.4.0-windows-x64-portable.zip"),Some("b".repeat(64)));
  assert_eq!(parse_sha256sums(&text,"crimson-v1.4.0-windows-x64-setup.exe.sig"),None);
  assert_eq!(parse_sha256sums(&text,"setup.exe"),None);
  assert_eq!(parse_sha256sums("",  "x"),None);
  let dup=format!("{h}  dup.exe\n{u}  dup.exe\n");
  assert_eq!(parse_sha256sums(&dup,"dup.exe"),None,"重复条目必须 fail-closed");
  let utf8_comment=format!("{}\n{h}  ok.exe\n","# 中文注释测试".repeat(10));
  assert_eq!(parse_sha256sums(&utf8_comment,"ok.exe"),Some(h),"含跨 64 字节多字节 UTF-8 注释不得 panic");
 }
 #[test] fn tampered_or_missing_checksum_deletes_file(){
  let dir=tempfile::tempdir().unwrap();
  let p=dir.path().join("pkg.exe");
  fs::write(&p,b"hello").unwrap();
  let good=sha(b"hello");
  assert_eq!(verify_file(&p,Some(&good.to_uppercase())).unwrap(),good);
  assert!(p.exists());
  let mut bad=good.clone();bad.replace_range(0..1,if good.starts_with('0'){"1"}else{"0"});
  assert!(verify_file(&p,Some(&bad)).is_err());
  assert!(!p.exists(),"篡改后必须删除临时文件");
  fs::write(&p,b"hello").unwrap();
  assert!(verify_file(&p,None).is_err());
  assert!(!p.exists(),"缺失校验值必须删除临时文件");
  let _guard=TEST_VERIFIED_LOCK.lock().unwrap_or_else(|e|e.into_inner());
  *VERIFIED.lock()=None;
  assert!(install().is_err(),"未校验通过时拒绝安装");
  // TOCTOU 复核：写入 VERIFIED 后若磁盘文件被篡改 1 字节，install() 必须拒绝并删除文件
  let p2=dir.path().join("toctou.exe");
  fs::write(&p2,b"original").unwrap();
  *VERIFIED.lock()=Some(Verified{version:"1.4.0".into(),verified_path:p2.clone(),sha256:sha(b"original"),is_portable:false});
  fs::write(&p2,b"tampered").unwrap();
  assert!(install().is_err(),"TOCTOU 篡改后必须拒绝启动");
  assert!(!p2.exists(),"TOCTOU 失败必须删除文件");
  assert!(VERIFIED.lock().is_none(),"TOCTOU 失败必须清空 VERIFIED");
 }
 #[test] fn hop_whitelist(){
  let u=|x:&str|url::Url::parse(x).unwrap();
  assert!(api_hop_ok(&u("https://api.github.com/repos/Runa-Asahii/Crimson/releases/latest")));
  assert!(!api_hop_ok(&u("https://github.com/Runa-Asahii/Crimson")));
  assert!(!api_hop_ok(&u("http://api.github.com/x")));
  assert!(!api_hop_ok(&u("https://api.github.com:8443/x")));
  let first="https://github.com/Runa-Asahii/Crimson/releases/download/v1.4.0/crimson-v1.4.0-windows-x64-setup.exe";
  assert!(download_hop_ok(0,&u(first)));
  assert!(!download_hop_ok(0,&u("https://github.com/evil/Crimson/releases/download/v1/a.exe")));
  assert!(!download_hop_ok(0,&u("https://objects.githubusercontent.com/x")));
  assert!(download_hop_ok(1,&u("https://objects.githubusercontent.com/github-production-release-asset/1")));
  assert!(download_hop_ok(1,&u("https://release-assets.githubusercontent.com/github-production-release-asset/1")));
  assert!(!download_hop_ok(1,&u("https://evil.example.com/a.exe")));
  assert!(!download_hop_ok(2,&u("https://raw.githubusercontent.com/a")));
  assert!(!download_hop_ok(1,&u("http://objects.githubusercontent.com/a")));
 }
 #[tokio::test] async fn guarded_fetch_blocks_ssrf(){
  let allow=|_:&url::Url|true;
  for bad in ["http://api.github.com/x","https://127.0.0.1/x","https://localhost/x","https://192.168.1.1/x","https://10.0.0.1/x","https://[::1]/x","https://api.github.com:8443/x","https://user:pw@api.github.com/x","https://169.254.1.1/x"]{
   assert!(crate::network::security::public_fetch_guarded(bad,1024,&[],&allow).await.is_err(),"{bad} 应被拦截");
  }
  let deny=|_:&url::Url|false;
  let e=crate::network::security::public_fetch_guarded("https://api.github.com/repos/Runa-Asahii/Crimson/releases/latest",1024,&[],&deny).await.unwrap_err().to_string();
  assert!(e.contains("非官方"),"{e}");
  let dir=tempfile::tempdir().unwrap();let dest=dir.path().join("x.bin");
  assert!(crate::network::security::public_download_guarded_to_file("https://127.0.0.1/x",&dest,1024,&[],&allow,|_,_|{}).await.is_err());
  assert!(!dest.exists());
 }
}
