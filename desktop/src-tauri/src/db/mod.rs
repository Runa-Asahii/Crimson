use crate::*;

pub mod media;
pub mod prefs;
pub mod backup;
pub mod seeds;
use rusqlite::{Connection,params};
use parking_lot::Mutex;
use std::sync::atomic::{AtomicBool,AtomicU64,Ordering};
use crate::sync::protocol::{id,Stamp,Peer,Meta};
pub const TABLES:[(&str,&str,&str);14]=[("characters","cards","CharacterCard"),("character_collections","collections","CharacterCollection"),("chats","chats","ChatSession"),("message_nodes","nodes","MessageNode"),("branch_bookmarks","bookmarks","BranchBookmark"),("connection_profiles","profiles","ConnectionProfile"),("prompt_presets","presets","PromptPreset"),("lorebooks","books","Lorebook"),("regex_scripts","scripts","RegexScript"),("personas","personas","Persona"),("quick_replies","replies","QuickReply"),("chat_variables","variables","ChatVariable"),("memory_entries","memories","MemoryEntry"),("config_snapshots","snapshots","ConfigSnapshot")];
pub struct Db{pub conn:Connection,pub data:V,pub meta:Meta}
pub struct Store{
 pub root:PathBuf,pub db:Mutex<Db>,pub generating:AtomicBool,pub stop:tokio::sync::Notify,pub changes:tokio::sync::broadcast::Sender<V>,
 pub injections:Mutex<V>,pub speech:Mutex<Option<std::process::Child>>,pub speech_seq:AtomicU64,
}
pub fn app_root()->Result<PathBuf>{
 let exe=std::env::current_exe()?;let dir=exe.parent().context("无法获取程序目录")?.to_owned();
 Ok(if dir.join("portable.flag").exists(){dir.join("data")}else{PathBuf::from(std::env::var_os("APPDATA").context("APPDATA")?).join("BarRoute")})
}
fn field(v:&V)->rusqlite::types::Value{match v{V::String(x)=>x.clone().into(),V::Number(_)=>num(v,0).into(),V::Bool(x)=>(*x as i64).into(),_=>rusqlite::types::Value::Null}}
pub fn normalized(data:&mut V)->Result<()>{
 let defs=models::defaults();
 for (_,k,name) in TABLES{
 let mut seen=HashSet::new();
 for row in data[k].as_array_mut().context("缺失数据表")?{
 let mut v=defs[name].clone();merge(&mut v,row);*row=v;
 let key=id(row);ensure!(!key.is_empty() && seen.insert(key),"主键无效或重复");
 }}
 ensure!(data["prefs"].is_object(),"偏好格式错误");let mut p=json!(models::PreferencesState::default());merge(&mut p,&data["prefs"]);data["prefs"]=p;
 let cards:HashSet<_>=list(&data["cards"]).iter().map(id).collect();
 data["chats"].as_array_mut().unwrap().retain(|v|cards.contains(s(&v["characterId"])));
 data["scripts"].as_array_mut().unwrap().retain(|v|v["scopedCharacterId"].is_null()||cards.contains(s(&v["scopedCharacterId"])));
 let chats:HashSet<_>=list(&data["chats"]).iter().map(id).collect();
 for k in ["nodes","bookmarks","variables","memories"]{data[k].as_array_mut().unwrap().retain(|v|chats.contains(s(&v["chatId"])))}
 let mut inspect_by_chat:HashMap<String,Vec<(i64,String)>>=HashMap::new();
 for n in list(&data["nodes"]){if !n["inspectionJson"].is_null(){inspect_by_chat.entry(s(&n["chatId"]).into()).or_default().push((num(&n["updatedAt"],0),id(n)));}}
 let mut keep_inspect:HashSet<String>=HashSet::new();
 for (_,mut items) in inspect_by_chat{items.sort_by_key(|x|std::cmp::Reverse(x.0));for (_,nid) in items.into_iter().take(5){keep_inspect.insert(nid);}}
 for n in data["nodes"].as_array_mut().unwrap(){if !n["inspectionJson"].is_null()&&!keep_inspect.contains(&id(n)){n["inspectionJson"]=V::Null;}}
 let mut valid_ids_by_chat:HashMap<String,HashSet<String>>=HashMap::new();
 let mut parents_by_chat:HashMap<String,HashSet<String>>=HashMap::new();
 let mut leaves_by_chat:HashMap<String,Vec<(i64,String,String)>>=HashMap::new();
 for n in list(&data["nodes"]).iter().filter(|v|v["deletedAt"].is_null()){
  let cid=s(&n["chatId"]).to_owned();
  let nid=id(n);
  valid_ids_by_chat.entry(cid.clone()).or_default().insert(nid.clone());
  if let Some(pid)=n["parentId"].as_str(){parents_by_chat.entry(cid.clone()).or_default().insert(pid.to_owned());}
  leaves_by_chat.entry(cid).or_default().push((num(&n["updatedAt"],0),nid,s(&n["parentId"]).to_owned()));
 }
 for c in data["chats"].as_array_mut().unwrap(){
  let cid=s(&c["id"]);
  let leaf_ok=c["activeLeafNodeId"].as_str().is_some_and(|lid|valid_ids_by_chat.get(cid).is_some_and(|set|set.contains(lid)));
  if !leaf_ok{
   let parents=parents_by_chat.get(cid);
   let leaf=leaves_by_chat.get(cid).and_then(|xs|xs.iter().filter(|(_,nid,_)|parents.is_none_or(|p|!p.contains(nid))).max_by_key(|(ts,nid,_)|(*ts,nid.as_str())).map(|(_,nid,_)|nid.clone()));
   c["activeLeafNodeId"]=json!(leaf);
  }
 }
 let snaps=data["snapshots"].as_array_mut().unwrap();snaps.sort_by_key(|v|std::cmp::Reverse(num(&v["createdAt"],0)));let mut counts=HashMap::new();snaps.retain(|v|{let n=counts.entry((v["targetType"].clone(),v["targetId"].clone())).or_insert(0);*n+=1;*n<=20});
 Ok(())
}
impl Store{
 pub fn new(root:PathBuf)->Result<Arc<Self>>{
 for d in ["media","assets","extensions"]{fs::create_dir_all(root.join(d))?}
 let root=root.canonicalize()?;let conn=Connection::open(root.join("bar-route.db"))?;
 conn.execute_batch("PRAGMA foreign_keys=ON;PRAGMA journal_mode=WAL;PRAGMA user_version=2;")?;conn.execute_batch(include_str!("schema.sql"))?;
 let mut data=json!({});
 for (t,k,_) in TABLES{let mut st=conn.prepare(&format!("SELECT payload FROM {t} ORDER BY rowid"))?;
 let rows=st.query_map([],|r|r.get::<_,String>(0))?.collect::<Result<Vec<_>,_>>()?;
 data[k]=V::Array(rows.iter().map(|s|serde_json::from_str(s)).collect::<Result<_,_>>()?);}
 let mut meta=Meta::default();
 for (query,dead) in [("SELECT tableName,entityId,updatedAt,contentHash FROM sync_meta",false),("SELECT tableName,entityId,deletedAt,originDeviceId FROM sync_tombstones",true)]{
 let mut st=conn.prepare(query)?;let mut rows=st.query([])?;while let Some(r)=rows.next()?{let t:String=r.get(0)?;let k:String=r.get(1)?;let tm:i64=r.get(2)?;let x:String=r.get(3)?;
 if !dead||tm>=now()-90*86400000{meta.entry(t).or_default().insert(k.clone(),if dead{Stamp::dead(k,tm)}else{Stamp::new(k,tm,x)});}}}
 let path=root.join("preferences.json");data["prefs"]=if path.exists(){let mut p=serde_json::from_slice(&fs::read(path)?)?;prefs::migrate_if_needed(&mut p);p}else{prefs::init()};
 let store=Arc::new(Self{root,db:Mutex::new(Db{conn,data,meta}),generating:AtomicBool::new(false),stop:tokio::sync::Notify::new(),changes:tokio::sync::broadcast::channel(64).0,injections:Mutex::new(json!({})),speech:Mutex::new(None),speech_seq:AtomicU64::new(0)});
 store.edit(|d|{
  let expired_cards:HashSet<String>=list(&d["cards"]).iter().filter(|v|num(&v["deletedAt"],i64::MAX)<=now()-604800000).filter_map(|v|v["embeddedLorebookId"].as_str().map(str::to_owned)).collect();
  for k in ["nodes","chats","cards"]{d[k].as_array_mut().unwrap().retain(|v|num(&v["deletedAt"],i64::MAX)>now()-604800000)}
  if !expired_cards.is_empty(){
   let mut used:HashSet<String>=HashSet::new();
   let alive_cards:HashSet<String>=list(&d["cards"]).iter().map(id).collect();
   for v in list(&d["cards"]){
    if let Some(eid)=v["embeddedLorebookId"].as_str(){used.insert(eid.to_owned());}
    for lid in list(&v["linkedLorebookIds"]){if let Some(x)=lid.as_str(){used.insert(x.to_owned());}}
   }
   for ch in list(&d["chats"]){
    if !alive_cards.contains(s(&ch["characterId"])){continue}
    for lid in list(&ch["linkedLorebookIds"]){if let Some(x)=lid.as_str(){used.insert(x.to_owned());}}
   }
   d["books"].as_array_mut().unwrap().retain(|bk|!(expired_cards.contains(s(&bk["id"]))&&!b(&bk["isGlobal"])&&!used.contains(s(&bk["id"]))));
  }
  seeds::initialize(d);Ok(())
 })?;
 media::clean(&store.root,&store.db.lock().data)?; Ok(store)
 }
 pub fn busy(&self)->bool{self.generating.load(Ordering::SeqCst)}
 pub fn data(&self)->V{self.db.lock().data.clone()}
 pub fn read<T>(&self,f:impl FnOnce(&V)->T)->T{f(&self.db.lock().data)}
 pub fn edit<T>(&self,f:impl FnOnce(&mut V)->Result<T>)->Result<T>{
 let mut db=self.db.lock();let mut d=db.data.clone();let ret=f(&mut d)?;self.commit(&mut db,d,None)?;Ok(ret)
 }
 pub fn commit(&self,db:&mut Db,mut d:V,incoming:Option<Meta>)->Result<()>{
 normalized(&mut d)?;let remote=incoming.is_some();let mut meta=incoming.unwrap_or_else(||db.meta.clone());
 let ts=now();let mut dirty=vec![];let tx=db.conn.transaction()?;
 for (t,k,_) in TABLES{
 let prev:BTreeMap<_,_>=list(&db.data[k]).iter().map(|v|(id(v),v)).collect();let next:BTreeMap<_,_>=list(&d[k]).iter().map(|v|(id(v),v)).collect();
 let stamps=meta.entry(t.into()).or_default();
 for (key,old) in &prev{if !next.contains_key(key){
 if t=="chat_variables"{tx.execute("DELETE FROM chat_variables WHERE chatId=? AND key=?",params![s(&old["chatId"]),s(&old["key"])])?;}else{tx.execute(&format!("DELETE FROM {t} WHERE id=?"),[key])?;}
 if !remote{let at=ts.max(stamps.get(key).map_or(0,|m|m.updated_at.saturating_add(1)));stamps.insert(key.clone(),Stamp::dead(key.clone(),at));}dirty.push(t);
 }}
 for (key,row) in next{
 let changed=prev.get(&key).copied()!=Some(row);
 if changed{match t{"characters"=>{tx.execute("INSERT INTO characters (`id`,`updatedAt`,`deletedAt`,`payload`) VALUES(?,?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`updatedAt`=excluded.`updatedAt`,`deletedAt`=excluded.`deletedAt`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["updatedAt"]),field(&row["deletedAt"]),row.to_string()])?;}
"character_collections"=>{tx.execute("INSERT INTO character_collections (`id`,`name`,`sortOrder`,`payload`) VALUES(?,?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`name`=excluded.`name`,`sortOrder`=excluded.`sortOrder`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["name"]),field(&row["sortOrder"]),row.to_string()])?;}
"chats"=>{tx.execute("INSERT INTO chats (`id`,`characterId`,`updatedAt`,`deletedAt`,`payload`) VALUES(?,?,?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`characterId`=excluded.`characterId`,`updatedAt`=excluded.`updatedAt`,`deletedAt`=excluded.`deletedAt`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["characterId"]),field(&row["updatedAt"]),field(&row["deletedAt"]),row.to_string()])?;}
"message_nodes"=>{tx.execute("INSERT INTO message_nodes (`id`,`chatId`,`parentId`,`siblingOrder`,`deletedAt`,`payload`) VALUES(?,?,?,?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`chatId`=excluded.`chatId`,`parentId`=excluded.`parentId`,`siblingOrder`=excluded.`siblingOrder`,`deletedAt`=excluded.`deletedAt`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["chatId"]),field(&row["parentId"]),field(&row["siblingOrder"]),field(&row["deletedAt"]),row.to_string()])?;}
"branch_bookmarks"=>{tx.execute("INSERT INTO branch_bookmarks (`id`,`chatId`,`payload`) VALUES(?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`chatId`=excluded.`chatId`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["chatId"]),row.to_string()])?;}
"connection_profiles"=>{tx.execute("INSERT INTO connection_profiles (`id`,`isDefault`,`payload`) VALUES(?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`isDefault`=excluded.`isDefault`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["isDefault"]),row.to_string()])?;}
"prompt_presets"=>{tx.execute("INSERT INTO prompt_presets (`id`,`isDefault`,`payload`) VALUES(?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`isDefault`=excluded.`isDefault`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["isDefault"]),row.to_string()])?;}
"lorebooks"=>{tx.execute("INSERT INTO lorebooks (`id`,`isGlobal`,`payload`) VALUES(?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`isGlobal`=excluded.`isGlobal`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["isGlobal"]),row.to_string()])?;}
"regex_scripts"=>{tx.execute("INSERT INTO regex_scripts (`id`,`scopedCharacterId`,`order`,`payload`) VALUES(?,?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`scopedCharacterId`=excluded.`scopedCharacterId`,`order`=excluded.`order`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["scopedCharacterId"]),field(&row["order"]),row.to_string()])?;}
"personas"=>{tx.execute("INSERT INTO personas (`id`,`isDefault`,`payload`) VALUES(?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`isDefault`=excluded.`isDefault`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["isDefault"]),row.to_string()])?;}
"quick_replies"=>{tx.execute("INSERT INTO quick_replies (`id`,`order`,`payload`) VALUES(?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`order`=excluded.`order`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["order"]),row.to_string()])?;}
"chat_variables"=>{tx.execute("INSERT INTO chat_variables (`chatId`,`key`,`payload`) VALUES(?,?,?) ON CONFLICT DO UPDATE SET `chatId`=excluded.`chatId`,`key`=excluded.`key`,`payload`=excluded.`payload`",rusqlite::params![field(&row["chatId"]),field(&row["key"]),row.to_string()])?;}
"memory_entries"=>{tx.execute("INSERT INTO memory_entries (`id`,`chatId`,`payload`) VALUES(?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`chatId`=excluded.`chatId`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["chatId"]),row.to_string()])?;}
"config_snapshots"=>{tx.execute("INSERT INTO config_snapshots (`id`,`targetType`,`targetId`,`createdAt`,`payload`) VALUES(?,?,?,?,?) ON CONFLICT DO UPDATE SET `id`=excluded.`id`,`targetType`=excluded.`targetType`,`targetId`=excluded.`targetId`,`createdAt`=excluded.`createdAt`,`payload`=excluded.`payload`",rusqlite::params![field(&row["id"]),field(&row["targetType"]),field(&row["targetId"]),field(&row["createdAt"]),row.to_string()])?;}
 _=>unreachable!()}dirty.push(t)}
 if !stamps.contains_key(&key)||changed&&!remote{
 let time=if changed{ts.max(stamps.get(&key).map(|m|m.updated_at.saturating_add(1)).unwrap_or(0))}else{num(&row["updatedAt"],ts)};
 stamps.insert(key.clone(),Stamp::new(key,time,sha(row.to_string())));}
 }
 let live_ids:HashSet<String>=list(&d[k]).iter().map(id).collect();
 stamps.retain(|k_id,m|m.deleted_at>0||live_ids.contains(k_id));
 }
 let prev_pref_hash=sha(prefs::portable_view(&db.data["prefs"]).to_string());
 let next_pref_hash=sha(prefs::portable_view(&d["prefs"]).to_string());
 let pref_sync_changed=next_pref_hash!=prev_pref_hash;
 if pref_sync_changed||!meta.contains_key("preferences"){
  if pref_sync_changed{dirty.push("preferences");}
  if !remote||!meta.contains_key("preferences"){
   let prev_at=meta.get("preferences").and_then(|m|m.get("prefs")).map_or(0,|m|m.updated_at);
   let next_at=if pref_sync_changed{ts.max(prev_at.saturating_add(1))}else{prev_at.max(ts)};
   meta.entry("preferences".into()).or_default().insert("prefs".into(),Stamp::new("prefs".into(),next_at,next_pref_hash));
  }
 }
 tx.execute("DELETE FROM sync_tombstones WHERE deletedAt<?",[ts-90*86400000])?;
 for (t,rows) in &mut meta{rows.retain(|_,m|m.deleted_at==0||m.deleted_at>=ts-90*86400000);
 for (key,m) in rows.iter(){if db.meta.get(t).and_then(|a|a.get(key))==Some(m){continue}
 tx.execute("DELETE FROM sync_meta WHERE tableName=? AND entityId=?",params![t,key])?;
 tx.execute("DELETE FROM sync_tombstones WHERE tableName=? AND entityId=?",params![t,key])?;
 if m.deleted_at>0{tx.execute("INSERT INTO sync_tombstones VALUES(?,?,?,?)",params![t,key,m.deleted_at,s(&d["prefs"]["syncDeviceId"])])?;}
 else{tx.execute("INSERT INTO sync_meta VALUES(?,?,?,?)",params![t,key,m.updated_at,m.hash])?;}
 }}
 if remote{for (t,rows) in &db.meta{for key in rows.keys(){if !meta.get(t).is_some_and(|m|m.contains_key(key)){for table in ["sync_meta","sync_tombstones"]{tx.execute(&format!("DELETE FROM {table} WHERE tableName=? AND entityId=?"),params![t,key])?;}}}}}
 tx.commit()?;
 let prefs_dirty=d["prefs"]!=db.data["prefs"]||!self.root.join("preferences.json").exists();
 let prefs_bytes=if prefs_dirty{Some(serde_json::to_vec(&d["prefs"])?)}else{None};
 let next_prefs=d["prefs"].clone();
 let origin_id=next_prefs["syncDeviceId"].clone();
 d["prefs"]=db.data["prefs"].clone();
 db.meta=meta;db.data=d;
 if let Some(bytes)=prefs_bytes{media::write(&self.root,"preferences.json",&bytes)?;}
 db.data["prefs"]=next_prefs;
 if !remote&&!dirty.is_empty(){dirty.sort();dirty.dedup();let _=self.changes.send(json!({"type":"delta","originDeviceId":origin_id,"tables":dirty,"maxUpdatedAt":ts}));}
 Ok(())
 }
 pub fn peers(&self)->Result<Vec<Peer>>{let db=self.db.lock();let mut stmt=db.conn.prepare("SELECT * FROM paired_devices")?;
 let rows=stmt.query_map([],|r|Ok(Peer{device_id:r.get(0)?,device_name:r.get(1)?,platform:r.get(2)?,last_host:r.get(3)?,last_port:r.get(4)?,encrypted_secret:r.get(5)?,auto_sync_enabled:r.get(6)?,sync_include_keys:r.get(7)?,sync_include_prefs:r.get(8)?,last_sync_at:r.get(9)?,paired_at:r.get(10)?}))?.collect::<Result<_,_>>()?;Ok(rows)}
 pub fn pair(&self,p:&Peer)->Result<()>{self.db.lock().conn.execute("INSERT OR REPLACE INTO paired_devices VALUES(?,?,?,?,?,?,?,?,?,?,?)",params![p.device_id,p.device_name,p.platform,p.last_host,p.last_port,p.encrypted_secret,p.auto_sync_enabled,p.sync_include_keys,p.sync_include_prefs,p.last_sync_at,p.paired_at])?;Ok(())}
}
pub fn put(d:&mut V,k:&str,row:V)->Result<()>{let rows=d[k].as_array_mut().context("未知表")?;let key=id(&row);if let Some(x)=rows.iter_mut().find(|x|id(x)==key){*x=row}else{rows.push(row)} Ok(())}
