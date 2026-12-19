use crate::*;
pub mod macro_engine;pub mod regex_engine;pub mod lorebook_engine;pub mod token_estimator;pub mod prompt_pipeline;pub mod card_codec;pub mod st_codec;pub mod jsonl_tree_codec;pub mod frontend_extractor;pub mod slash_command;pub mod vector_memory;pub mod extension_manifest;pub mod copilot;
pub fn fill(kind:&str,v:V)->V{let mut d=models::defaults()[kind].clone();merge(&mut d,&v);d}
pub fn find<'a>(d:&'a V,k:&str,id:&V)->&'a V{list(&d[k]).iter().find(|v|v["id"]==*id).unwrap_or(&V::Null)}
pub fn active<'a>(d:&'a V,k:&str,id:&V)->&'a V{let v=find(d,k,id);if v.is_object(){v}else{list(&d[k]).iter().find(|p|b(&p["isDefault"])).or_else(||list(&d[k]).first()).unwrap_or(&V::Null)}}
pub fn chain(d:&V,c:&V)->Vec<V>{let rows:HashMap<_,_>=list(&d["nodes"]).iter().filter(|x|x["chatId"]==c["id"]).map(|v|(s(&v["id"]),v)).collect();let mut out=vec![];let mut seen=HashSet::new();let mut id=s(&c["activeLeafNodeId"]);while let Some(n)=rows.get(id){if !seen.insert(id){break}if n["deletedAt"].is_null(){out.push((*n).clone())}id=s(&n["parentId"])}out.reverse();out}
pub fn re(p:&str)->regex::Regex{
 static CACHE:std::sync::LazyLock<parking_lot::Mutex<HashMap<String,regex::Regex>>>=std::sync::LazyLock::new(Default::default);
 {let map=CACHE.lock();if let Some(rx)=map.get(p){return rx.clone();}}
 let rx=regex::Regex::new(p).expect("static pattern");
 let mut map=CACHE.lock();
 if map.len()>=256{map.clear();}
 map.insert(p.to_owned(),rx.clone());
 rx
}
