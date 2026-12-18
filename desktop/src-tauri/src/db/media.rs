use crate::*;

use std::io::Cursor;
pub fn safe_entry(path:&str)->Result<&str>{
 let reserved=|seg:&str|{let stem=seg.split('.').next().unwrap_or("").to_uppercase();matches!(stem.as_str(),"CON"|"NUL"|"PRN"|"AUX"|"COM1"|"COM2"|"COM3"|"COM4"|"COM5"|"COM6"|"COM7"|"COM8"|"COM9"|"LPT1"|"LPT2"|"LPT3"|"LPT4"|"LPT5"|"LPT6"|"LPT7"|"LPT8"|"LPT9")};
 ensure!(!path.is_empty()&&path.len()<1024&&!path.contains(['\\','\0',':','*','?','"','<','>','|'])&&!path.split('/').any(|k|k.is_empty()||k=="."||k==".."||k.ends_with(['.',' '])||reserved(k)||k.chars().any(char::is_control)),"无效相对路径"); Ok(path)
}
pub fn inside(root:&Path,relative:&str)->Result<PathBuf>{
 let base=root.canonicalize()?;let mut file=base.clone();
 for part in safe_entry(relative)?.split('/') {file.push(part);if file.exists(){ensure!(file.canonicalize()?.starts_with(&base),"禁止目录越界")}}
 Ok(file)
}
pub fn write(root:&Path,path:&str,data:&[u8])->Result<PathBuf>{
 let file=inside(root,path)?; let parent=file.parent().unwrap();fs::create_dir_all(parent)?;
 ensure!(parent.canonicalize()?.starts_with(root.canonicalize()?));
 let mut temp=tempfile::NamedTempFile::new_in(parent)?;std::io::Write::write_all(&mut temp,data)?;temp.persist(&file)?;Ok(file)
}
pub fn media(root:&Path,bytes:&[u8],kind:&str)->Result<String>{
 ensure!(bytes.len()<=64*1024*1024);let mut data=Vec::new();
 let ext=if kind=="font"{ttf_parser::Face::parse(bytes,0).map_err(|_|anyhow::anyhow!("字体无效"))?; data.extend(bytes);"ttf"}else{
 let mut r=image::ImageReader::new(Cursor::new(bytes)).with_guessed_format()?;
 let mut limits=image::Limits::default();limits.max_image_width=Some(16384);limits.max_image_height=Some(16384);limits.max_alloc=Some(256*1024*1024);r.limits(limits);let mut img=r.decode()?;
 if img.width().max(img.height())>3072{img=img.thumbnail(3072,3072)}
 img.write_to(&mut Cursor::new(&mut data),image::ImageFormat::Png)?;
 if data.len()>3_200_000{
  data.clear();
  if img.width().max(img.height())>2048{img=img.thumbnail(2048,2048)}
  let mut enc=image::codecs::jpeg::JpegEncoder::new_with_quality(&mut data,88);
  enc.encode_image(&img.to_rgb8())?;
  "jpg"
 }else{"png"}};
 let rel=format!("media/{}.{}",&sha(&data)[..32],ext);Ok(write(root,&rel,&data)?.to_string_lossy().into_owned())
}
pub fn read_owned(root:&Path,path:&str)->Result<Vec<u8>>{
 let file=Path::new(path).canonicalize()?;
 ensure!(["assets","media","extensions"].iter().any(|dir|file.starts_with(root.join(dir))) && file.is_file()&&file.metadata()?.len()<=64*1024*1024,"文件不可读"); Ok(fs::read(file)?)
}
pub fn paths_opt(v:&mut V, f:&mut impl FnMut(&str,&str,&str)->Result<Option<String>>)->Result<()>{
 fn visit(v:&mut V,id:&str,f:&mut impl FnMut(&str,&str,&str)->Result<Option<String>>)->Result<()>{
 if let Some(arr)=v.as_array_mut(){for x in arr{visit(x,id,f)?}}
 if let Some(o)=v.as_object_mut(){
 let id=o.get("id").and_then(V::as_str).unwrap_or(id).to_owned();
 for (k,x) in o{
 if matches!(k.as_str(),"avatarPath"|"fontPath"|"globalBgPath"|"chatBackgroundPath"|"localPath"|"localDir"){
 if !s(x).is_empty(){*x=match f(s(x),k,&id)?{Some(v)=>json!(v),None=>V::Null}}}
 else if k=="imagePaths"{if let Some(a)=x.as_array_mut(){
  let mut next=Vec::with_capacity(a.len());
  for p in a.iter(){let ps=s(p);if !ps.is_empty(){if let Some(mapped)=f(ps,k,&id)?{next.push(json!(mapped))}}}
  *a=next;
 }}
 else if matches!(k.as_str(),"assets"|"installedExtensions"|"cards"|"nodes"|"personas"|"prefs"|"characters"|"message_nodes"){visit(x,&id,f)?}
 }}
 Ok(())}
 visit(v,"",f)
}
pub fn paths(v:&mut V, f:&mut impl FnMut(&str,&str,&str)->Result<String>)->Result<()>{
 paths_opt(v,&mut |p,k,id|Ok(Some(f(p,k,id)?)))
}
pub fn portable(root:&Path,v:&mut V)->Result<BTreeMap<String,PathBuf>>{
 let mut files=BTreeMap::new();
 let root=root.canonicalize()?;
 paths_opt(v,&mut |path,k,id|{
 let Ok(p)=Path::new(path).canonicalize() else {return Ok(None)};
 if !(p.starts_with(&root)&&["media","assets","extensions"].iter().any(|d|p.starts_with(root.join(d)))){return Ok(None)}
 let rel=p.strip_prefix(&root)?.to_string_lossy().replace('\\',"/");
 if k=="localDir"{
  if !p.is_dir(){return Ok(None)}
  let slug=crate::engine::extension_manifest::sanitize_slug(id);
  if rel!=format!("extensions/{id}")&&rel!=format!("extensions/{slug}"){return Ok(None)}
  for entry in walkdir::WalkDir::new(&p){let e=entry?;if e.file_type().is_file(){let file=e.path().canonicalize()?;ensure!(file.starts_with(&p));files.insert(file.strip_prefix(&root)?.to_string_lossy().replace('\\',"/"),file);}}
 }
 else {if !p.is_file(){return Ok(None)} files.insert(rel.clone(),p);}
 Ok(Some(rel))
 })?; Ok(files)
}
pub fn restore_paths(root:&Path,v:&mut V)->Result<()>{
 paths_opt(v,&mut |path,k,id|{
 let slug=crate::engine::extension_manifest::sanitize_slug(id);
 ensure!(path.starts_with("media/")||path.starts_with("assets/")||k=="localDir"&&(path==format!("extensions/{id}")||path==format!("extensions/{slug}")));
 let file=inside(root,path)?; if k=="localDir"{if !file.is_dir(){fs::create_dir_all(&file)?;} }else{ensure!(file.is_file(),"缺少媒体文件");}
 Ok(Some(file.to_string_lossy().into_owned()))})
}
pub fn clean(root:&Path,data:&V)->Result<()>{
 let mut paths_set=HashSet::new();
 paths(&mut data.clone(),&mut |p,_,_|{
  paths_set.insert(p.to_lowercase());
  if let Ok(canon)=Path::new(p).canonicalize(){paths_set.insert(canon.to_string_lossy().to_lowercase());}
  Ok(p.into())
 })?;
 for name in ["media","assets"]{for e in walkdir::WalkDir::new(root.join(name)).into_iter().flatten(){
  let key=e.path().canonicalize().unwrap_or_else(|_|e.path().to_path_buf()).to_string_lossy().to_lowercase();
  if e.file_type().is_file() && !paths_set.contains(&key) && e.metadata()?.modified()?.elapsed().is_ok_and(|d|d.as_secs()>7*86400){fs::remove_file(e.path())?}
 }} Ok(())
}
