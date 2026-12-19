use crate::*;

use serde::{Serialize,Deserialize};
use crate::db::{Store,TABLES,prefs,media};
use std::net::IpAddr;
pub const PROTO:&str="barroute-sync-v1";
pub fn local(ip:IpAddr)->bool{match ip{IpAddr::V4(a)=>a.is_private()||a.is_loopback()||a.octets()[..2].starts_with(&[100])&&(64..128).contains(&a.octets()[1]),IpAddr::V6(a)=>a.is_loopback()||a.is_unique_local()||a.is_unicast_link_local()||a.to_ipv4_mapped().is_some_and(|x|local(x.into()))}}
#[derive(Debug,Default,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct Peer{pub device_id:String,pub device_name:String,pub platform:String,pub last_host:String,pub last_port:u16,#[serde(skip)]pub encrypted_secret:String,pub auto_sync_enabled:bool,pub sync_include_keys:bool,pub sync_include_prefs:bool,pub last_sync_at:i64,pub paired_at:i64}
impl Peer{pub fn key(&self)->Result<Vec<u8>>{super::crypto_envelope::dec(&crypto::open(&self.encrypted_secret)?)}}
#[derive(Debug,Default,Clone,Serialize,Deserialize,PartialEq)]
#[serde(default,rename_all="camelCase")]
pub struct Stamp{pub id:String,pub updated_at:i64,pub deleted_at:i64,pub hash:String}
impl Stamp{
 pub fn new(id:String,updated_at:i64,hash:String)->Self{Self{id,updated_at,deleted_at:0,hash}}
 pub fn dead(id:String,t:i64)->Self{Self{id,updated_at:t,deleted_at:t,hash:"~".into()}}
 pub fn wins(&self,old:Option<&Self>)->bool{old.is_none_or(|m|(self.updated_at.max(self.deleted_at),&self.hash)>(m.updated_at.max(m.deleted_at),&m.hash))}
}
pub type Meta=BTreeMap<String,BTreeMap<String,Stamp>>;
pub fn id(row:&V)->String{if row.get("id").is_some(){s(&row["id"]).into()}else{format!("{}:{}",s(&row["chatId"]),s(&row["key"]))}}
pub fn relative(path:&str)->Result<&str>{ensure!(["media/","assets/","extensions/"].iter().any(|p|path.starts_with(p)));media::safe_entry(path)}
pub fn file_list(files:BTreeMap<String,PathBuf>)->Result<Vec<V>>{
 use sha2::Digest;
 use std::io::Read;
 files.into_iter().map(|(rel,path)|{
  let size=path.metadata()?.len();ensure!(size<=64*1024*1024);
  let mut r=std::io::BufReader::new(fs::File::open(&path)?);
  let mut h=sha2::Sha256::new();let mut buf=[0u8;65536];
  loop{let n=r.read(&mut buf)?;if n==0{break}h.update(&buf[..n]);}
  Ok(json!({"relPath":rel,"size":size,"sha256":hex::encode(h.finalize())}))
 }).collect()
}
pub fn manifest(store:&Store,since:i64,p:&Peer)->Result<V>{
 let db=store.db.lock();let mut d=db.data.clone();let meta=db.meta.clone();drop(db);if !p.sync_include_prefs{d["prefs"]=V::Null}
 let files=file_list(media::portable(&store.root,&mut d)?)?;
 let mut tables=json!({});for(t,m) in &meta{if t!="preferences"{tables[t]=json!(m.values().filter(|v|v.updated_at.max(v.deleted_at)>=since).collect::<Vec<_>>())}}
 Ok(json!({"tables":tables,"files":files,"prefsMeta":meta.get("preferences").and_then(|m|m.get("prefs")).filter(|_|p.sync_include_prefs),"isGenerating":store.busy(),"includeKeys":p.sync_include_keys,"includePrefs":p.sync_include_prefs,"auto":p.auto_sync_enabled}))
}
pub fn packet(store:&Store,p:&Peer,req:&V)->Result<V>{
 let db=store.db.lock();let mut d=db.data.clone();let mut meta=db.meta.clone();drop(db);
 let include=p.sync_include_prefs&&b(&req["includePrefs"]);
 if !include{d["prefs"]=V::Null;meta.remove("preferences");}
 media::portable(&store.root,&mut d)?;
 let keys=prefs::strip(&mut d,p.sync_include_keys&&b(&req["includeKeys"]),false)?;
 if let Some(obj)=d["prefs"].as_object_mut(){for k in prefs::LOCAL{obj.remove(k);}}
 let mut entities=json!({});
 for(t,k,_)in TABLES{
 let ids:HashSet<_>=list(&req["entities"][t]).iter().map(s).collect();
 let filter=req["entities"].is_object();let selected=|key:&str|!filter||ids.contains(key);
 let emitted:Vec<_>=list(&d[k]).iter().filter(|v|selected(&id(v))).collect();
 let emitted_ids:HashSet<String>=emitted.iter().map(|v|id(v)).collect();
 entities[t]=json!(emitted);
 if let Some(rows)=meta.get_mut(t){rows.retain(|row_id,st|selected(row_id)&&(st.deleted_at>0||emitted_ids.contains(row_id)));}
 }
 Ok(json!({"entities":entities,"meta":meta,"prefs":if include{d["prefs"].clone()}else{V::Null},"keys":keys,"mode":req["mode"]}))
}
pub fn apply(store:&Store,p:&Peer,mut packet:V)->Result<usize>{
 ensure!(!store.busy(),"GENERATION_IN_PROGRESS");
 let replace=packet["mode"]=="REPLACE_REMOTE";
 let remote:Meta=serde_json::from_value(packet["meta"].clone())?;
 let mut db=store.db.lock();ensure!(!store.busy(),"GENERATION_IN_PROGRESS");let mut meta=db.meta.clone();
 let mut data=db.data.clone();let mut incoming=json!({});
 for(t,k,_)in TABLES{incoming[k]=packet["entities"][t].take();if replace{ensure!(incoming[k].is_array(),"覆盖缺失数据表")}}
 if p.sync_include_prefs&&packet["prefs"].is_object(){incoming["prefs"]=packet["prefs"].take()}else{incoming["prefs"]=V::Null}
 media::restore_paths(&store.root,&mut incoming)?;
 let keys=if p.sync_include_keys{packet["keys"].take()}else{V::Null};
 prefs::recover(&data,&mut incoming,&keys)?;
 let mut count=0;
 for(t,k,_)in TABLES{
 let stamps=meta.entry(t.into()).or_default();
 let mut rows:BTreeMap<String,V>=list(&data[k]).iter().map(|v|(id(v),v.clone())).collect();
 if replace{rows.clear();stamps.clear();}
 let input:HashMap<_,_>=list(&incoming[k]).iter().map(|v|(id(v),v)).collect();
 if let Some(m)=remote.get(t){for(key,st) in m{
 ensure!(st.id==*key);
 let win=st.wins(stamps.get(key));
 if st.deleted_at>0{if win{rows.remove(key);stamps.insert(key.clone(),st.clone());count+=1}continue}
 let new=input.get(key).context("缺失同步数据")?;
 let old=rows.get(key);let mut row=if win{(*new).clone()}else if let Some(x)=old{x.clone()}else{continue};
 if k=="chats"{if let Some(previous)=old{
  let mut tr=if win{previous["translations"].clone()}else{new["translations"].clone()};
  merge(&mut tr,&row["translations"]);if tr.is_object(){row["translations"]=tr;}
 }}
 let tr_changed=k=="chats"&&old.is_some()&&row["translations"]!=(if win{new["translations"].clone()}else{old.unwrap()["translations"].clone()});
 if win||tr_changed{
  let mut next_st=if win{st.clone()}else{stamps.get(key).cloned().unwrap_or_else(||st.clone())};
  if tr_changed{
   next_st.updated_at=next_st.updated_at.max(now()).saturating_add(1);
   next_st.hash=sha(row.to_string());
  }
  stamps.insert(key.clone(),next_st);count+=1
 }
 rows.insert(key.clone(),row);
 }}
 data[k]=V::Array(rows.into_values().collect());
 }
 if p.sync_include_prefs&&incoming["prefs"].is_object(){if let Some(st)=remote.get("preferences").and_then(|m|m.get("prefs")){
 let stamps=meta.entry("preferences".into()).or_default();
 if replace||st.wins(stamps.get("prefs")){prefs::keep(&data["prefs"],&mut incoming["prefs"]);data["prefs"]=incoming["prefs"].take();stamps.insert("prefs".into(),st.clone());count+=1;}
 }}
 if p.sync_include_keys&&keys.as_object().is_some_and(|m|!m.is_empty()){
  prefs::secrets(&mut data,|item,sec_id|{
   if let Some(plain)=keys[sec_id].as_str().filter(|x|!x.is_empty()){
    let cur=item["encryptedApiKey"].as_str().and_then(|e|crypto::open(e).ok());
    if cur.as_deref()!=Some(plain){item["encryptedApiKey"]=json!(crypto::seal(plain)?);count+=1;}
   }
   if item.get("extraHeaders").is_some(){
    let h=&keys[format!("headers:{sec_id}")];
    if h.is_object()&&item["extraHeaders"]!=*h{item["extraHeaders"]=h.clone();count+=1;}
   }
   Ok(())
  })?;
 }
 ensure!(!list(&data["presets"]).is_empty(),"预设不可为空");
 store.commit(&mut db,data,Some(meta))?;Ok(count)
}
pub fn request(local:&V,other:&V,keys:bool,prefs:bool,full:bool)->V{
 let mut ids=json!({});
 if !full{for(t,_,_)in TABLES{
 let known:HashMap<_,_>=list(&local["tables"][t]).iter().map(|m|(s(&m["id"]),m)).collect();
 ids[t]=if keys&&t=="connection_profiles"{
  json!(list(&other["tables"][t]).iter().map(|v|&v["id"]).collect::<Vec<_>>())
 }else{
  json!(list(&other["tables"][t]).iter().filter(|v|known.get(s(&v["id"])).copied()!=Some(*v)).map(|v|&v["id"]).collect::<Vec<_>>())
 };
 }}
 json!({"entities":if full{V::Null}else{ids},"includeKeys":keys,"includePrefs":prefs&&(full||keys||local["prefsMeta"]!=other["prefsMeta"]),"mode":if full{"REPLACE_REMOTE"}else{"MERGE"}})
}
