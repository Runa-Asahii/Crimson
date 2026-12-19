use crate::*;

use super::{fill,st_codec as st};
use base64::{Engine,engine::general_purpose::STANDARD as B64};
use std::io::{Read,Cursor};
const SIG:&[u8]=b"\x89PNG\r\n\x1a\n";
const LIMIT:usize=33554432;
fn inflate(src:&[u8])->Result<Vec<u8>>{let mut out=vec![];flate2::read::ZlibDecoder::new(src).take(LIMIT as u64+1).read_to_end(&mut out)?;ensure!(out.len()<=LIMIT);Ok(out)}
fn pop(x:&[u8])->Result<&[u8]>{Ok(&x[x.iter().position(|c|*c==0).context("元数据缺少分隔符")?+1..])}
fn chunk(out:&mut Vec<u8>,name:&[u8],data:&[u8]){out.extend((data.len()as u32).to_be_bytes());let start=out.len();out.extend(name);out.extend(data);let crc=crc32fast::hash(&out[start..]);out.extend(crc.to_be_bytes())}
pub fn png(input:&[u8],insert:Option<(&V,&V)>)->Result<(V,Vec<u8>)>{
 ensure!(input.starts_with(SIG));let mut out=SIG.to_vec();let mut i=8;let mut found=V::Null;
 loop{let len=u32::from_be_bytes(input.get(i..i+4).context("PNG 不完整")?.try_into()?)as usize;
 let src=input.get(i+4..i+len+12).context("PNG 损坏")?;let kind=&src[..4];let bytes=&src[4..len+4];ensure!(crc32fast::hash(&src[..len+4]).to_be_bytes()==src[len+4..],"CRC32");
 let key_bytes=bytes.split(|c|*c==0).next().unwrap_or(&[]);
 let v3=key_bytes.eq_ignore_ascii_case(b"ccv3");
 let is_chara=v3||key_bytes.eq_ignore_ascii_case(b"chara");
 if matches!(kind,b"iTXt"|b"tEXt"|b"zTXt")&&is_chara{
  if insert.is_none()&&(found.is_null()||v3){
   let parsed_opt=(||->Result<V>{
    let x=pop(bytes)?;
    let raw=match kind{
     b"zTXt"=>{ensure!(!x.is_empty()&&x[0]==0,"zTXt");inflate(&x[1..])?},
     b"iTXt"=>{ensure!(x.len()>=2);let v=pop(pop(&x[2..])?)?;if x[0]==1{ensure!(x[1]==0,"iTXt");inflate(v)?}else{v.to_vec()}},
     _=>x.to_vec()
    };
    ensure!(raw.len()<=LIMIT);
    let b64_clean:Vec<u8>=raw.iter().copied().filter(|b|!b.is_ascii_whitespace()).collect();
    let decoded=B64.decode(&b64_clean).unwrap_or(raw);
    let clean=decoded.strip_prefix(b"\xef\xbb\xbf").unwrap_or(&decoded);
    let parsed=serde_json::from_slice::<V>(clean)?;
    ensure!(parsed.is_object());
    let _=parse(&parsed)?;
    Ok(parsed)
   })();
   if let Ok(parsed)=parsed_opt{found=parsed;}
  }
 }else{if kind==b"IEND"{if let Some((a,b))=insert{for(tag,v)in[("chara",a),("ccv3",b)]{let x=format!("{tag}\0{}",B64.encode(v.to_string()));ensure!(x.len()<=LIMIT);chunk(&mut out,b"tEXt",x.as_bytes())}}}chunk(&mut out,kind,bytes)}
 if kind==b"IEND"{break}i+=len+12}
 ensure!(insert.is_some()||found.is_object(),"无角色元数据");Ok((found,out))
}
const FIELDS:[(&str,&str);16]=[("name","name"),("description","description"),("personality","personality"),("scenario","scenario"),("first_mes","firstMessage"),("alternate_greetings","alternateGreetings"),("mes_example","mesExample"),("system_prompt","systemPrompt"),("post_history_instructions","postHistoryInstructions"),("creator_notes","creatorNotes"),("creator","creator"),("character_version","characterVersion"),("tags","tags"),("group_only_greetings","groupOnlyGreetings"),("firstMessage","firstMessage"),("mesExample","mesExample")];
pub fn parse(root:&V)->Result<V>{
 let v=if root["data"].is_object(){&root["data"]}else{root};ensure!(!s(&v["name"]).is_empty(),"角色缺少名称");
 let id=uid();let ext=&v["extensions"];let depth=&ext["depth_prompt"];
 let mut raw_clean=root.clone();
 if let Some(d)=raw_clean.get_mut("data").and_then(V::as_object_mut){
  d.remove("character_book");
  if let Some(ex)=d.get_mut("extensions").and_then(V::as_object_mut){ex.remove("regex_scripts");}
 }else if let Some(d)=raw_clean.as_object_mut(){
  d.remove("character_book");
  if let Some(ex)=d.get_mut("extensions").and_then(V::as_object_mut){ex.remove("regex_scripts");}
 }
 let mut card=fill("CharacterCard",json!({"id":id,"createdAt":now(),"updatedAt":now(),"specVersion":if root["spec"]=="chara_card_v3"{3}else if root["data"].is_object(){2}else{1},"depthPrompt":s(&depth["prompt"]),"depthPromptDepth":num(&depth["depth"],4),"depthPromptRole":st::role(&depth["role"]),"rawExtensionsJson":raw_clean.to_string()}));
 for (a,k) in FIELDS{if v[a].is_string()&&card[k].is_string()||v[a].is_array()&&card[k].is_array(){card[k]=v[a].clone()}}
 if let Some(titles)=ext["bar_route"]["greetingTitles"].as_object(){
  let mut cleaned=serde_json::Map::new();
  for(k,val)in titles{
   if k.parse::<i64>().is_ok(){
    if let Some(sv)=val.as_str(){cleaned.insert(k.clone(),json!(sv));}
    else if val.is_number()||val.is_boolean(){cleaned.insert(k.clone(),json!(val.to_string()));}
   }
  }
  card["greetingTitles"]=V::Object(cleaned);
 }
 let book=if v["character_book"].is_object(){let book=st::lore(&v["character_book"]);card["embeddedLorebookId"]=book["id"].clone();book}else{V::Null};
 let scripts:Vec<_>=list(&ext["regex_scripts"]).iter().filter(|v|v.is_object()).map(|x|st::script(x,json!(id))).collect();
 Ok(json!({"card":card,"book":book,"scripts":scripts}))
}
pub fn encode(d:&V,c:&V,version:i64)->V{
 let mut root=st::raw(c);let mut v=if root["data"].is_object(){root["data"].clone()}else{root.clone()};
 for(a,k)in FIELDS.into_iter().take(14){v[a]=c[k].clone()}
 if !v["extensions"].is_object(){v["extensions"]=json!({})}
 let ext=&mut v["extensions"];
 merge(ext,&json!({"depth_prompt":{"prompt":c["depthPrompt"],"role":s(&c["depthPromptRole"]).to_lowercase(),"depth":c["depthPromptDepth"]},"bar_route":{"greetingTitles":c["greetingTitles"]},"regex_scripts":list(&d["scripts"]).iter().filter(|x|x["scopedCharacterId"]==c["id"]).map(|x|st::export("scripts",x)).collect::<Vec<_>>()}));
 let book=super::find(d,"books",&c["embeddedLorebookId"]);if book.is_object(){v["character_book"]=st::export("books",book)}
 if version==1{return v}
 root["spec"]=json!(format!("chara_card_v{version}"));root["spec_version"]=json!(format!("{version}.0"));root["data"]=v;root
}
pub fn import(store:&db::Store,bytes:&[u8])->Result<V>{
 let mut files=BTreeMap::new();let mut avatar=None;
 let root=if bytes.starts_with(SIG){let (data,pic)=png(bytes,None)?;avatar=Some(pic);data}else if bytes.starts_with(b"PK"){files=db::backup::unpack(bytes)?;let raw_card=files.get("card.json").context("缺少 card.json")?;serde_json::from_slice(raw_card.strip_prefix(b"\xef\xbb\xbf").unwrap_or(raw_card))?}else{serde_json::from_slice(bytes.strip_prefix(b"\xef\xbb\xbf").unwrap_or(bytes))?};
 let mut bundle=parse(&root)?;let card=&mut bundle["card"];let id=card["id"].clone();let mut assets=vec![];let mut preferred=false;
 for a in list(&root["data"]["assets"]){let Some(raw_path)=s(&a["uri"]).strip_prefix("embeded://").or_else(||s(&a["uri"]).strip_prefix("embedded://"))else{continue};let path=raw_path.trim_start_matches('/');db::media::safe_entry(path)?;
 let Some(data)=files.get(path)else{continue};let rel=format!("assets/{}/{path}",s(&id));let file=db::media::write(&store.root,&rel,data)?;
 assets.push(json!({"name":s(&a["name"]),"type":s(&a["type"]),"ext":s(&a["ext"]),"localPath":file}));
 if a["type"]=="icon"&&!preferred{preferred=a["name"]=="main";card["avatarPath"]=json!(file)}
 }
 if let Some(pic)=avatar{card["avatarPath"]=json!(db::media::media(&store.root,&pic,"image")?)}
 card["assets"]=json!(assets);
 store.edit(|d|{if bundle["book"].is_object(){db::put(d,"books",bundle["book"].clone())?}for r in list(&bundle["scripts"]){db::put(d,"scripts",r.clone())?}db::put(d,"cards",bundle["card"].clone())?;Ok(id)})
}
pub fn export(store:&db::Store,d:&V,c:&V,kind:&str)->Result<Vec<u8>>{
 if kind=="json"{return Ok(serde_json::to_vec_pretty(&encode(d,c,num(&c["specVersion"],3)))?)}
 let mut v=encode(d,c,3);
 let avatar=c["avatarPath"].as_str().and_then(|p|db::media::read_owned(&store.root,p).ok()).and_then(|b|image::load_from_memory(&b).ok()).unwrap_or_else(||image::DynamicImage::new_rgb8(480,640));
 let mut pic=Cursor::new(vec![]);avatar.write_to(&mut pic,image::ImageFormat::Png)?;
 if kind=="png"{return Ok(png(pic.get_ref(),Some((&encode(d,c,2),&v)))?.1)}
 let mut files=BTreeMap::new();let mut assets=vec![];let mut items=list(&c["assets"]).to_vec();
 if !items.iter().any(|a|a["type"]=="icon"&&a["name"]=="main"){items.push(json!({"type":"icon","name":"main","ext":"png"}))}
 let clean_seg=|raw:&str,fb:&str|->String{let t:String=raw.chars().filter(|ch|ch.is_ascii_alphanumeric()||matches!(ch,'_'|'-')).collect();if t.is_empty(){fb.to_owned()}else{t}};
 for(i,a)in items.iter().enumerate(){
  let main=a["type"]=="icon"&&a["name"]=="main";
  let safe_type=clean_seg(s(&a["type"]),"other");
  let safe_ext=if main{"png".to_owned()}else{clean_seg(s(&a["ext"]),"png")};
  let path=format!("assets/{safe_type}/{i}.{safe_ext}");db::media::safe_entry(&path)?;
  let data=if main{pic.get_ref().clone()}else{let Ok(bytes)=db::media::read_owned(&store.root,s(&a["localPath"]))else{continue};bytes};
  files.insert(path.clone(),data);assets.push(json!({"type":safe_type,"name":a["name"],"ext":safe_ext,"uri":format!("embeded://{path}")}))
 }
 v["data"]["assets"]=json!(assets);files.insert("card.json".into(),v.to_string().into_bytes());db::backup::archive(files)
}

#[cfg(test)] mod tests{
 use super::*;
 use std::io::Write;
 fn zip(data:&[u8])->Vec<u8>{let mut w=flate2::write::ZlibEncoder::new(vec![],flate2::Compression::fast());w.write_all(data).unwrap();w.finish().unwrap()}
 #[test]fn compressed_chunks_crc_and_limit(){
 for kind in [b"iTXt",b"zTXt",b"tEXt"]{
 let data=B64.encode(br#"{"name":"v1"}"#);let mut out=SIG.to_vec();let mut buf=b"chara\0".to_vec();
 match kind{b"iTXt"=>buf.extend([vec![1,0,0,0],zip(data.as_bytes())].concat()),b"zTXt"=>{buf.push(0);buf.extend(zip(data.as_bytes()))},_=>buf.extend(data.as_bytes())}
 chunk(&mut out,kind,&buf);chunk(&mut out,b"IEND",&[]);assert_eq!(png(&out,None).unwrap().0["name"],"v1");}
 assert!(inflate(&zip(&vec![65;LIMIT+1])).is_err());
 }}
