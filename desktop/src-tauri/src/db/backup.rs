use crate::*;

use super::{Store,media,prefs,TABLES};
use std::io::{Read,Write,Cursor};
pub fn archive(files:BTreeMap<String,Vec<u8>>)->Result<Vec<u8>>{
 let mut z=zip::ZipWriter::new(Cursor::new(vec![]));
 for (path,data) in files{z.start_file(media::safe_entry(&path)?,zip::write::SimpleFileOptions::default())?;z.write_all(&data)?;}
 Ok(z.finish()?.into_inner())
}
pub fn unpack(data:&[u8])->Result<BTreeMap<String,Vec<u8>>>{
 let mut z=zip::ZipArchive::new(Cursor::new(data))?;ensure!(z.len()<=20000);let mut total=0;let mut files=BTreeMap::new();
 for i in 0..z.len(){let f=z.by_index(i)?;let raw=f.name().replace('\\',"/");let trimmed=raw.trim_start_matches("./").trim_end_matches('/');if f.is_dir()||trimmed.is_empty()||trimmed.starts_with("__MACOSX/"){continue}let path=media::safe_entry(trimmed)?.to_string();
 let max=if path.ends_with(".json"){192*1024*1024}else{64*1024*1024};
 let mut buf=vec![];f.take(max+1).read_to_end(&mut buf)?;total+=buf.len();ensure!(buf.len()<=max as usize&&total<=768*1024*1024);ensure!(files.insert(path,buf).is_none())}
 Ok(files)
}
pub fn export(store:&Store,include:bool)->Result<Vec<u8>>{
 let mut d=store.data();let mut files=BTreeMap::new();
 for (r,p) in media::portable(&store.root,&mut d)?{files.insert(r,fs::read(p)?);}
 let keys=prefs::strip(&mut d,include,true)?;
 for key in prefs::BACKUP_STRIP_LOCAL{d["prefs"].as_object_mut().unwrap().remove(key);}
 for(t,k,_)in TABLES{files.insert(format!("{t}.json"),serde_json::to_vec(&d[k])?);}
 files.insert("preferences.json".into(),serde_json::to_vec(&d["prefs"])?);
 files.insert("manifest.json".into(),serde_json::to_vec(&json!({"schema":1,"timestamp":now(),"plainKeys":include}))?);
 if include{files.insert("keys.json".into(),serde_json::to_vec(&keys)?);}
 archive(files)
}
pub fn restore(store:&Store,bytes:&[u8])->Result<()>{
 ensure!(!store.busy());let files=unpack(bytes)?;
 let get=|name:&str|->Result<V>{Ok(serde_json::from_slice(files.get(name).context("备份文件不全")?)?)};
 ensure!(get("manifest.json")?["schema"]==1);
 let mut d=json!({"prefs":get("preferences.json")?});
 prefs::migrate_if_needed(&mut d["prefs"]);
 for(t,k,_)in TABLES{d[k]=get(&format!("{t}.json"))?;}
 ensure!(!list(&d["presets"]).is_empty());
 let keys=if files.contains_key("keys.json"){get("keys.json")?}else{V::Null};
 prefs::secrets(&mut d,|p,id|{p["encryptedApiKey"]=if let Some(k)=keys[id].as_str(){json!(crypto::seal(k)?)}else{V::Null};if keys.is_null()&&p.get("extraHeaders").is_some(){p["extraHeaders"]=json!({})}Ok(())})?;
 let n=list(&d["nodes"]).len();super::normalized(&mut d)?;ensure!(n==list(&d["nodes"]).len());
 let staging=tempfile::tempdir_in(&store.root)?;
 for(path,content)in &files{if path.contains('/'){super::super::sync::protocol::relative(path)?;media::write(staging.path(),path,content)?;}}
 media::restore_paths(staging.path(),&mut d.clone())?;
 let ext_backup_root=tempfile::tempdir_in(&store.root)?;
 let mut backed_up_slugs:Vec<String>=vec![];
 let mut created_slugs:Vec<String>=vec![];
 let mut ext_slugs:HashSet<String>=HashSet::new();
 for path in files.keys(){
  if let Some(rest)=path.strip_prefix("extensions/"){
   if let Some((slug,_))=rest.split_once('/'){if !slug.is_empty(){ext_slugs.insert(slug.to_owned());}}
  }
 }
 let res=store.edit(|local|{
  ensure!(!store.busy());prefs::keep(&local["prefs"],&mut d["prefs"]);
  for slug in &ext_slugs{
   let dst=media::inside(&store.root,&format!("extensions/{slug}"))?;
   let bak=ext_backup_root.path().join(slug);
   if dst.exists(){
    fs::rename(&dst,&bak)?;
    backed_up_slugs.push(slug.clone());
   }else{
    created_slugs.push(slug.clone());
   }
  }
  let write_res=(||->Result<()>{
   for(path,content)in &files{if path.contains('/'){media::write(&store.root,path,content)?;}}
   media::restore_paths(&store.root,&mut d)?;
   Ok(())
  })();
  if let Err(e)=write_res{
   for slug in &created_slugs{if let Ok(dst)=media::inside(&store.root,&format!("extensions/{slug}")){let _=fs::remove_dir_all(dst);}}
   for slug in &backed_up_slugs{
    if let Ok(dst)=media::inside(&store.root,&format!("extensions/{slug}")){let _=fs::remove_dir_all(&dst);let _=fs::rename(ext_backup_root.path().join(slug),dst);}
   }
   return Err(e);
  }
  *local=d;Ok(())
 });
 if res.is_err(){
  for slug in &created_slugs{if let Ok(dst)=media::inside(&store.root,&format!("extensions/{slug}")){let _=fs::remove_dir_all(dst);}}
  for slug in &backed_up_slugs{
   let bak=ext_backup_root.path().join(slug);
   if bak.exists(){if let Ok(dst)=media::inside(&store.root,&format!("extensions/{slug}")){let _=fs::remove_dir_all(&dst);let _=fs::rename(bak,dst);}}
  }
  if backed_up_slugs.iter().any(|slug|ext_backup_root.path().join(slug).exists()){
   let kept=ext_backup_root.keep();
   eprintln!("扩展回滚未完成，旧扩展已保留在 {}",kept.display());
  }
 }
 res
}
