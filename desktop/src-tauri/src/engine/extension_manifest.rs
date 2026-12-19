use crate::{*,engine::re};

pub fn sanitize_slug(name:&str)->String{
 let cleaned=re(r"[^a-zA-Z0-9._-]+").replace_all(name,"_");
 let collapsed=re(r"\.{2,}").replace_all(&cleaned,".");
 let trimmed=collapsed.trim_matches(['.','_','-']).chars().take(80).collect::<String>();
 if trimmed.is_empty(){"ext".into()}else{trimmed}
}
pub fn slug(name:&str)->Result<&str>{ensure!(name.len()<=120&&name.chars().all(|c|c.is_alphanumeric()||matches!(c,'-'|'_'|'.')));db::media::safe_entry(name)}
pub fn parse(o:&V,id:&str,url:&str,branch:&str)->Result<V>{
 let raw_js=s(&o["js"]).trim().replace('\\',"/");
 let js_trim=raw_js.trim_start_matches("./");
 let js=if js_trim.is_empty(){"index.js"}else{js_trim};
 let raw_css=s(&o["css"]).trim().replace('\\',"/");
 let css=raw_css.trim_start_matches("./");
 db::media::safe_entry(js)?;if !css.is_empty(){db::media::safe_entry(css)?;}
 let display=if !s(&o["display_name"]).trim().is_empty(){s(&o["display_name"])}else if !s(&o["name"]).trim().is_empty(){s(&o["name"])}else{id};
 let home=if !s(&o["homePage"]).trim().is_empty(){s(&o["homePage"])}else{s(&o["homepage"])};
 Ok(super::fill("InstalledExtension",json!({"id":slug(id)?,"displayName":display,"sourceUrl":url,"branch":branch,"jsEntry":js,"cssEntry":css,"loadingOrder":num(&o["loading_order"],100),"author":s(&o["author"]),"version":s(&o["version"]),"homePage":home,"updatedAt":now(),"installedAt":now(),"enabled":true})))
}
