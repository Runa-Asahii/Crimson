CREATE TABLE IF NOT EXISTS `characters` (`id` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `payload` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE INDEX IF NOT EXISTS `index_characters_updatedAt` ON `characters` (`updatedAt`);
CREATE INDEX IF NOT EXISTS `index_characters_deletedAt` ON `characters` (`deletedAt`);
CREATE TABLE IF NOT EXISTS `character_collections` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE TABLE IF NOT EXISTS `chats` (`id` TEXT NOT NULL, `characterId` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `payload` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`characterId`) REFERENCES `characters`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE INDEX IF NOT EXISTS `index_chats_characterId_updatedAt` ON `chats` (`characterId`, `updatedAt`);
CREATE INDEX IF NOT EXISTS `index_chats_deletedAt` ON `chats` (`deletedAt`);
CREATE TABLE IF NOT EXISTS `message_nodes` (`id` TEXT NOT NULL, `chatId` TEXT NOT NULL, `parentId` TEXT, `siblingOrder` INTEGER NOT NULL, `deletedAt` INTEGER, `payload` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE INDEX IF NOT EXISTS `index_message_nodes_chatId_parentId_siblingOrder` ON `message_nodes` (`chatId`, `parentId`, `siblingOrder`);
CREATE INDEX IF NOT EXISTS `index_message_nodes_deletedAt` ON `message_nodes` (`deletedAt`);
CREATE TABLE IF NOT EXISTS `branch_bookmarks` (`id` TEXT NOT NULL, `chatId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE INDEX IF NOT EXISTS `index_branch_bookmarks_chatId` ON `branch_bookmarks` (`chatId`);
CREATE TABLE IF NOT EXISTS `connection_profiles` (`id` TEXT NOT NULL, `isDefault` INTEGER NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE INDEX IF NOT EXISTS `index_connection_profiles_isDefault` ON `connection_profiles` (`isDefault`);
CREATE TABLE IF NOT EXISTS `prompt_presets` (`id` TEXT NOT NULL, `isDefault` INTEGER NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE INDEX IF NOT EXISTS `index_prompt_presets_isDefault` ON `prompt_presets` (`isDefault`);
CREATE TABLE IF NOT EXISTS `lorebooks` (`id` TEXT NOT NULL, `isGlobal` INTEGER NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE INDEX IF NOT EXISTS `index_lorebooks_isGlobal` ON `lorebooks` (`isGlobal`);
CREATE TABLE IF NOT EXISTS `regex_scripts` (`id` TEXT NOT NULL, `scopedCharacterId` TEXT, `order` INTEGER NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE INDEX IF NOT EXISTS `index_regex_scripts_scopedCharacterId_order` ON `regex_scripts` (`scopedCharacterId`, `order`);
CREATE TABLE IF NOT EXISTS `personas` (`id` TEXT NOT NULL, `isDefault` INTEGER NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE INDEX IF NOT EXISTS `index_personas_isDefault` ON `personas` (`isDefault`);
CREATE TABLE IF NOT EXISTS `quick_replies` (`id` TEXT NOT NULL, `order` INTEGER NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE INDEX IF NOT EXISTS `index_quick_replies_order` ON `quick_replies` (`order`);
CREATE TABLE IF NOT EXISTS `chat_variables` (`chatId` TEXT NOT NULL, `key` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`chatId`, `key`), FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE TABLE IF NOT EXISTS `memory_entries` (`id` TEXT NOT NULL, `chatId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`chatId`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE INDEX IF NOT EXISTS `index_memory_entries_chatId` ON `memory_entries` (`chatId`);
CREATE TABLE IF NOT EXISTS `config_snapshots` (`id` TEXT NOT NULL, `targetType` TEXT NOT NULL, `targetId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE INDEX IF NOT EXISTS `index_config_snapshots_targetType_targetId_createdAt` ON `config_snapshots` (`targetType`, `targetId`, `createdAt`);
CREATE TABLE IF NOT EXISTS sync_meta (
       tableName TEXT NOT NULL,
       entityId TEXT NOT NULL,
       updatedAt INTEGER NOT NULL,
       contentHash TEXT NOT NULL,
       PRIMARY KEY (tableName, entityId)
   );

   CREATE TABLE IF NOT EXISTS sync_tombstones (
       tableName TEXT NOT NULL,
       entityId TEXT NOT NULL,
       deletedAt INTEGER NOT NULL,
       originDeviceId TEXT NOT NULL,
       PRIMARY KEY (tableName, entityId)
   );

   CREATE TABLE IF NOT EXISTS paired_devices (
       deviceId TEXT NOT NULL PRIMARY KEY,
       deviceName TEXT NOT NULL,
       platform TEXT NOT NULL,           -- "android" | "windows"
       lastHost TEXT NOT NULL,
       lastPort INTEGER NOT NULL,
       encryptedSecret TEXT NOT NULL,    -- KeyStore(Android) / DPAPI(Windows) 加密后的 32B pairSecret Base64
       autoSyncEnabled INTEGER NOT NULL DEFAULT 0,
       syncIncludeKeys INTEGER NOT NULL DEFAULT 0,
       syncIncludePrefs INTEGER NOT NULL DEFAULT 1,
       lastSyncAt INTEGER NOT NULL DEFAULT 0,
       pairedAt INTEGER NOT NULL
   );