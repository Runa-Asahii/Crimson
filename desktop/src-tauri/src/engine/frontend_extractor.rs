use crate::*;

use super::re;
pub fn extract(text:&str)->Vec<V>{
 let rx=re(r#"(?is)\x60\x60\x60([^\n\x60]*)\n(.*?)\x60\x60\x60|\x60[^\n\x60]+\x60|<!--.*?-->|<!doctype[^>]*>|<(/?)([a-z][a-z0-9:-]*)\b(?:[^<>"']|"[^"]*"|'[^']*')*>"#);
 let mut out=vec![];let mut start=0;let mut pos=0;let mut stack=Vec::<String>::new();let mut raw=String::new();let mut visible=false;
 let flush=|out:&mut Vec<V>,raw:&mut String,visible:&mut bool|{if !raw.is_empty(){out.push(json!({"html":raw,"isInvisibleScriptOnly":!*visible}));raw.clear();*visible=false}};
 for c in rx.captures_iter(text){let m=c.get(0).unwrap();let name=c.get(4).map(|x|x.as_str().to_lowercase()).unwrap_or_default();let close=c.get(3).is_some_and(|x|!x.as_str().is_empty());
 if stack.is_empty(){
 let fence=c.get(1).is_some_and(|x|x.as_str().trim().eq_ignore_ascii_case("html"));
 if !fence&&!matches!(name.as_str(),"div"|"html"|"details"|"section"|"main"|"form"|"table"|"svg"|"canvas"|"article"|"button"|"style"|"script"|"body"|"iframe"|"aside"|"header"|"fieldset"|"ul"|"ol"|"pre")&&!m.as_str().to_ascii_lowercase().starts_with("<!doctype"){continue}
 if close{continue}
 let prior=&text[pos..m.start()];if !prior.trim().is_empty(){flush(&mut out,&mut raw,&mut visible);out.push(json!({"text":prior}))}
 start=m.start();
 if fence{let inner=&c[2];raw.push_str(inner);visible|=!re(r"(?is)<(?:script|style)\b[^>]*>.*?</(?:script|style)>").replace_all(inner,"").trim().is_empty();pos=m.end();continue}
 visible|=!matches!(name.as_str(),"script"|"style"|"");
 }
 if let Some(top)=stack.last(){if matches!(top.as_str(),"script"|"style")&&(!close||*top!=name){continue}}
 if close{if let Some(i)=stack.iter().rposition(|n|n==&name){stack.truncate(i)}}else if !matches!(name.as_str(),""|"br"|"input"|"meta"|"img"|"hr"|"link"|"source"|"area"|"base"|"embed"|"track"|"wbr"|"col"|"param")&&!m.as_str().ends_with("/>"){stack.push(name)}
 if stack.is_empty(){raw.push_str(&text[start..m.end()]);pos=m.end()}
 }
 if !stack.is_empty(){raw.push_str(&text[start..]);pos=text.len()}
 flush(&mut out,&mut raw,&mut visible);if pos<text.len(){out.push(json!({"text":&text[pos..]}))}out
}
