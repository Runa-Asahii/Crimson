use crate::{*,engine::re};

pub fn sanitize_slug(name:&str)->String{
 let cleaned=re(r"[^a-zA-Z0-9._-]+").replace_all(name,"_");
 let collapsed=re(r"\.{2,}").replace_all(&cleaned,".");
 let trimmed=collapsed.trim_matches(['.','_','-']).chars().take(80).collect::<String>();
 if trimmed.is_empty(){"ext".into()}else{trimmed}
}
pub fn slug(name:&str)->Result<&str>{ensure!(name.len()<=120&&name.chars().all(|c|c.is_alphanumeric()||matches!(c,'-'|'_'|'.')));db::media::safe_entry(name)}
pub fn parse(o:&V,id:&str,url:&str,branch:&str)->Result<V>{
 let js=o["js"].as_str().unwrap_or("index.js").trim_start_matches("./");let css=s(&o["css"]).trim_start_matches("./");
 db::media::safe_entry(js)?;if !css.is_empty(){db::media::safe_entry(css)?;}
 Ok(super::fill("InstalledExtension",json!({"id":slug(id)?,"displayName":o["display_name"].as_str().unwrap_or(id),"sourceUrl":url,"branch":branch,"jsEntry":js,"cssEntry":css,"loadingOrder":num(&o["loading_order"],100),"author":s(&o["author"]),"version":s(&o["version"]),"homePage":s(&o["homePage"]),"updatedAt":now(),"installedAt":now(),"enabled":true})))
}
