use crate::*;

use super::{re,macro_engine::Macros};
fn normalize_js_classes(src:&str)->String{
 let chars:Vec<char>=src.chars().collect();
 let mut out=String::with_capacity(src.len()+8);
 let mut i=0;let mut in_class=false;
 while i<chars.len(){
  let ch=chars[i];
  if ch=='\\'&&i+1<chars.len(){
   if chars[i+1]=='/'{out.push('/');i+=2;continue}
   out.push(ch);out.push(chars[i+1]);i+=2;continue
  }
  if !in_class&&ch=='['{
   // JS empty/negated-empty character classes: `[]` or `[^]` (NOT `[]a]` or `[^]]`)
   if i+1<chars.len()&&chars[i+1]==']'&&(i+2>=chars.len()||chars[i+2]!=']'){
    let mut k=i+2;let mut has_close=false;
    while k<chars.len(){if chars[k]=='\\'{k+=2;continue}if chars[k]==']'{has_close=true;break}k+=1;}
    if !has_close{out.push_str(r"(?!)");i+=2;continue}
   }else if i+2<chars.len()&&chars[i+1]=='^'&&chars[i+2]==']'{
    let mut k=i+3;let mut has_close=false;
    while k<chars.len(){if chars[k]=='\\'{k+=2;continue}if chars[k]==']'{has_close=true;break}k+=1;}
    if !has_close{out.push_str(r"[\s\S]");i+=3;continue}
   }
   in_class=true;out.push(ch);i+=1;continue
  }
  if in_class&&ch==']'{in_class=false;}
  out.push(ch);i+=1;
 }
 out
}
pub fn compile(pattern:&str,insensitive:bool)->Result<(fancy_regex::Regex,bool)>{
 let mut source=pattern;let mut flags="g";
 if let Some((p,f))=source.strip_prefix('/').and_then(|v|v.rsplit_once('/')).filter(|(_,f)|f.chars().all(|x|"gimsuydv".contains(x))){source=p;flags=f}
 let mut mode:String=flags.chars().filter(|c|"ims".contains(*c)).collect();if insensitive&&!mode.contains('i'){mode.push('i')}
 let x=normalize_js_classes(source);let expr=if mode.is_empty(){x}else{format!("(?{mode}){x}")};
 Ok((fancy_regex::RegexBuilder::new(&expr).backtrack_limit(200000).build()?,flags.contains('g')))
}
pub fn apply(script:&V,text:&str,depth:i64,m:&mut Macros)->Result<String>{
 if b(&script["disabled"])||depth<num(&script["minDepth"],0)||depth>num(&script["maxDepth"],i64::MAX)||s(&script["findRegex"]).is_empty(){return Ok(text.into())}
 let mode=num(&script["substituteRegex"],0);
 let pat=if mode==0{s(&script["findRegex"]).to_owned()}else{m.resolve(s(&script["findRegex"]),false,mode==2)};
 // Expand macros in replaceString (never regex-escaped) while preserving {{match}}
 let repl_raw=s(&script["replaceString"]).replace("{{match}}","\u{e000}MATCH\u{e000}");
 let repl=m.resolve(&repl_raw,false,false).replace("\u{e000}MATCH\u{e000}","{{match}}");
 let trims:Vec<String>=list(&script["trimStrings"]).iter().map(|t|m.resolve(s(t),false,false)).filter(|t|!t.is_empty()).collect();
 let (rx,all)=compile(&pat,false)?;
 let caps=re(r"(?i)\{\{match\}\}|\$(?:\$|&|[0-9]{1,2})");let mut out=String::new();let mut i=0;let mut count=0usize;
 for hit in rx.captures_iter(text){let hit=hit?;let h=hit.get(0).unwrap();out.push_str(&text[i..h.start()]);
 let groups=hit.len().saturating_sub(1);
 out.push_str(&caps.replace_all(&repl,|c:&regex::Captures|{
  let tok=&c[0];
  if tok=="$$"{return "$".to_string()}
  let mut value=if tok=="$&"||tok.eq_ignore_ascii_case("{{match}}"){
   hit.get(0).map(|v|v.as_str().to_owned()).unwrap_or_default()
  }else if let Some(num_str)=tok.strip_prefix('$'){
   let n=num_str.parse::<usize>().unwrap_or(0);
   if n>=1&&n<=groups{
    hit.get(n).map(|v|v.as_str().to_owned()).unwrap_or_default()
   }else if n>=10&&n/10>=1&&n/10<=groups{
    let first=n/10;let rest=n%10;
    format!("{}{rest}",hit.get(first).map(|v|v.as_str()).unwrap_or(""))
   }else{
    return tok.to_owned();
   }
  }else{
   return tok.to_owned();
  };
  for trim in &trims{value=value.replace(trim,"")}
  value
 }));
 count+=1;ensure!(out.len()<33554432&&count<=10_000);i=h.end();if !all{break}}
 out.push_str(&text[i..]);Ok(out)
}
pub fn run(d:&V,card:&V,placement:&str,raw:&str,depth:i64,prompt:bool,m:&mut Macros)->String{
 let mut scripts=list(&d["scripts"]).iter().collect::<Vec<_>>();scripts.sort_by_key(|v|num(&v["order"],0));
 let mut t=raw.to_owned();for x in scripts{
  let md_only=b(&x["markdownOnly"]);let pr_only=b(&x["promptOnly"]);
  let skip=if prompt{md_only&&!pr_only}else{pr_only&&!md_only};
  if (!x["scopedCharacterId"].is_null()&&x["scopedCharacterId"]!=card["id"])||!list(&x["placement"]).iter().any(|p|p==placement)||skip{continue}
  if let Ok(v)=apply(x,&t,depth,m){t=v}
 }t
}
pub fn split(raw:&str)->V{
 let mut options:Vec<String>=vec![];let mut draws=vec![];let prefix=re(r"^\s*(?:[-*•·]|[\(（]?(?:\d+|[a-zA-Z])[\)）.、:：\-])\s*");
 let text=re(r"(?is)<options\b[^>]*>(.*?)</options>").replace_all(raw,|c:&regex::Captures|{
  for p in c[1].split(['|','\n']).map(|p|prefix.replace(p,"").trim().to_owned()).filter(|p|!p.is_empty()){
   if !options.contains(&p){options.push(p);}
  }
  ""
 });
 let text=re(r"(?is)<draw\b[^>]*>(.*?)</draw>").replace_all(&text,|c:&regex::Captures|{draws.push(c[1].trim().to_string());""});
 json!({"text":text.trim(),"options":options,"draws":draws})
}
