use crate::*;

use engine::*;
fn detect(path:&Path,data:&[u8])->Result<&'static str>{
 Ok(match path.extension().and_then(|x|x.to_str()).unwrap_or("").to_lowercase().as_str(){
 "png"|"charx"=>"cards","jsonl"=>"chats","zip"=>{let files=db::backup::unpack(data)?;if files.contains_key("preferences.json"){"backup"}else if files.contains_key("card.json"){"cards"}else{"extension"}},
 "json"=>{let v:V=serde_json::from_slice(data.strip_prefix(b"\xef\xbb\xbf").unwrap_or(data))?;
 if v.is_array()||v.get("findRegex").is_some()||v.get("regex_scripts").is_some(){"scripts"}else if v.get("entries").is_some(){"books"}else if ["prompts","prompt_order","generationSettings","temperature","openai_max_tokens"].iter().any(|k|v.get(k).is_some()){"presets"}else{"cards"}},
 _=>bail!("未知文件类型")})
}
pub fn command(store:&db::Store,op:&str,v:&V)->Result<V>{
 if op=="io.preview"{
 use std::os::windows::process::CommandExt;
 let path=store.root.join("preview.html");
 let body=engine::re(r"(?is)<meta\b[^>]*>").replace_all(s(&v["html"]),"");
 let doc=format!(r#"<!doctype html><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none';style-src 'unsafe-inline';img-src data:;form-action 'none';base-uri 'none'"><title>Bar Route</title>{body}"#);
 fs::write(&path,doc)?;std::process::Command::new("explorer.exe").arg(path).creation_flags(0x08000000).spawn()?;return Ok(V::Null)}
 let path=Path::new(s(&v["path"]));let k=s(&v["kind"]);let id=&v["id"];
 if op=="io.export"{let d=store.data();let x=find(&d,k,id);ensure!(x.is_object());let data=match k{
 "cards"=>card_codec::export(store,&d,x,s(&v["format"]))?,
 "chats"=>jsonl_tree_codec::export(&d,x).into_bytes(),
 "presets"|"books"|"scripts"=>serde_json::to_vec_pretty(&st_codec::export(k,x))?,_=>bail!("不可导出")};fs::write(path,data)?;return Ok(V::Null)}
 ensure!(path.metadata()?.len()<=768*1024*1024);
 let data=fs::read(path)?;let kind=detect(path,&data)?;
 if op=="io.detect"{return Ok(json!(kind))}
 match kind{
 "cards"=>card_codec::import(store,&data),
 "backup"=>{db::backup::restore(store,&data)?;Ok(V::Null)},
 "extension"=>network::extension_installer::install(store,&data,"","",""),
 "chats"=>store.edit(|d|{let card=find(d,"cards",id).clone();ensure!(card.is_object(),"请先选择角色");jsonl_tree_codec::import(d,&card,std::str::from_utf8(&data)?)}),
 _=>store.edit(|d|{let o:V=serde_json::from_slice(data.strip_prefix(b"\xef\xbb\xbf").unwrap_or(&data))?;
 let rows=match kind{"presets"=>vec![st_codec::preset(&o)],"books"=>vec![st_codec::lore(&o)],_=>{
 let a=if o.is_array(){list(&o)}else if o["regex_scripts"].is_array(){list(&o["regex_scripts"])}else{std::slice::from_ref(&o)};
 a.iter().filter(|v|v.is_object()).map(|x|st_codec::script(x,id.clone())).collect()}};
 let mut last=V::Null;for r in rows{last=r["id"].clone();db::put(d,kind,r)?}Ok(last)})
 }
}
