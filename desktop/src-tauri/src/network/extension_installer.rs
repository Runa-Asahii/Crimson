use crate::*;

use engine::extension_manifest::*;
pub fn install(store:&db::Store,data:&[u8],source:&str,branch:&str,requested:&str)->Result<V>{
 let files=db::backup::unpack(data)?;
 let manifest=files.keys().filter(|x|{let lo=x.to_ascii_lowercase();lo=="manifest.json"||lo.ends_with("/manifest.json")}).min_by_key(|v|v.len());
 let (prefix,o)=if let Some(m)=manifest{
  let raw=std::str::from_utf8(&files[m])?.trim_start_matches('\u{feff}');
  let cut=m.len().saturating_sub("manifest.json".len());
  (&m[..cut],serde_json::from_str::<V>(raw)?)
 }else if let Some((entry_name,idx))=["index.js","dist/index.js","main.js"].into_iter().find_map(|cand|{
  let suffix=format!("/{cand}");
  files.keys().filter(|x|x.as_str()==cand||x.ends_with(&suffix)).min_by_key(|v|v.len()).map(|k|(cand,k))
 }){
  let cut=idx.len().saturating_sub(entry_name.len());
  (&idx[..cut],json!({"js":entry_name}))
 }else{bail!("缺少 manifest.json 或入口脚本")};
 let hash=sha(data);let name=prefix.trim_end_matches('/').split('/').next_back().unwrap_or("").trim_end_matches("-main").trim_end_matches("-master");
 let raw_id=if !requested.is_empty(){requested}else if name.is_empty(){o["id"].as_str().unwrap_or(&hash[..14])}else{name};
 let id_owned=sanitize_slug(raw_id);let id=slug(&id_owned)?;
 let mut ext=parse(&o,id,source,branch)?;let dir=db::media::inside(&store.root,&format!("extensions/{id}"))?;
 let temp=tempfile::tempdir_in(&store.root)?;let stage=temp.path().join("new");fs::create_dir(&stage)?;
 for(path,bytes)in &files{if let Some(rel)=path.strip_prefix(prefix){if !rel.is_empty(){db::media::write(&stage,rel,bytes)?;}}}
 ensure!(db::media::inside(&stage,s(&ext["jsEntry"]))?.is_file(),"缺少扩展入口");
 ext["localDir"]=json!(dir);
 let old=temp.path().join("old");if dir.exists(){fs::rename(&dir,&old)?}
 let result=(||{fs::rename(&stage,&dir)?;store.edit(|d|{
 let list=d["prefs"]["installedExtensions"].as_array_mut().context("扩展列表")?;
 if let Some(x)=list.iter_mut().find(|x|x["id"]==id){for k in ["enabled","settingsJson","installedAt"]{ext[k]=x[k].clone()}*x=ext.clone()}else{list.push(ext.clone())}Ok(ext)
 })})();
 if result.is_err(){if dir.exists(){let _=fs::rename(&dir,&stage);}if old.exists(){let _=fs::rename(&old,&dir);}}result
}
pub fn remove(store:&db::Store,id:&str)->Result<V>{
 let dir=db::media::inside(&store.root,&format!("extensions/{}",slug(id)?))?;
 let has_dir=dir.exists();
 if has_dir{
  ensure!(dir.is_dir()&&dir.canonicalize()?.parent()==Some(store.root.join("extensions").as_path()));
 }
 store.edit(|d|{let list=d["prefs"]["installedExtensions"].as_array_mut().context("扩展列表")?;ensure!(list.iter().any(|e|e["id"]==id));list.retain(|x|x["id"]!=id);Ok(())})?;
 if has_dir{fs::remove_dir_all(dir)?;}
 Ok(V::Null)
}
pub async fn git(store:&db::Store,url:&str,id:&str)->Result<V>{
 git_with_branch(store,url,"",id).await
}
pub async fn git_with_branch(store:&db::Store,url:&str,branch_hint:&str,id:&str)->Result<V>{
 let u=super::security::check(url.trim(),false)?;let host=u.host_str().context("仓库")?.to_ascii_lowercase();
 let host_norm=host.strip_prefix("www.").unwrap_or(&host);
 let mut candidates:Vec<(String,String,String)>=vec![];
 if u.path().to_ascii_lowercase().ends_with(".zip"){
  let fname=u.path().rsplit('/').next().unwrap_or("ext").trim_end_matches(".zip").to_owned();
  candidates.push((u.to_string(),branch_hint.to_owned(),fname));
 }else{
  let mut path=u.path().trim_matches('/').trim_end_matches(".git").to_owned();
  let mut detected_branch=branch_hint.trim().to_owned();
  if let Some((repo_part,br_part))=path.split_once("/tree/"){
   let (rp,bp)=(repo_part.to_owned(),br_part.trim_matches('/').to_owned());
   path=rp;if detected_branch.is_empty(){detected_branch=bp;}
  }else if let Some((repo_part,br_part))=path.split_once("/-/tree/"){
   let (rp,bp)=(repo_part.to_owned(),br_part.trim_matches('/').to_owned());
   path=rp;if detected_branch.is_empty(){detected_branch=bp;}
  }
  ensure!(path.split('/').count()>=2,"无效仓库路径");
  for part in path.split('/'){slug(part)?;}
  let name=path.split('/').next_back().unwrap_or("ext").to_owned();
  let branches:Vec<String>=if detected_branch.is_empty(){vec!["main".into(),"master".into()]}else{vec![detected_branch]};
  for br in branches{
   let enc_br=percent_encoding::utf8_percent_encode(&br,percent_encoding::NON_ALPHANUMERIC).to_string();
   let gh_br=br.split('/').map(|seg|percent_encoding::utf8_percent_encode(seg,percent_encoding::NON_ALPHANUMERIC).to_string()).collect::<Vec<_>>().join("/");
   let dl=match host_norm{
    "github.com"=>format!("https://codeload.github.com/{path}/zip/refs/heads/{gh_br}"),
    "gitlab.com"=>format!("https://gitlab.com/{path}/-/archive/{enc_br}/{name}-{enc_br}.zip"),
    "gitee.com"=>format!("https://gitee.com/{path}/repository/archive/{enc_br}.zip"),
    "gitcode.com"|"gitcode.net"=>format!("https://{host_norm}/{path}/repository/archive/{enc_br}.zip"),
    _=>bail!("不支持该仓库域名")
   };
   candidates.push((dl,br,name.clone()));
  }
 }
 for (dl,br,name) in candidates{
  let Ok(bytes)=super::security::public_fetch(&dl,128*1024*1024).await else{continue};
  if bytes.is_empty(){continue}
  if let Ok(v)=install(store,&bytes,url,&br,if id.is_empty(){&name}else{id}){return Ok(v)}
 }
 bail!("无法安装，请确认仓库链接、分支或选择本地 ZIP")
}
