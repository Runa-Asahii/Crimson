use crate::*;

use super::macro_engine::*;
pub fn split(x:&str)->Vec<(String,bool)>{
 let mut chars=x.chars().peekable();let mut cmd=String::new();let mut out=vec![];let mut quote=None;let mut pipe=false;
 while let Some(c)=chars.next(){
  if c=='\\'&&matches!(chars.peek(),Some('|'|'\\')){cmd.push(chars.next().unwrap());continue}
  if quote==Some(c){quote=None;cmd.push(c);continue}
  if quote.is_none(){
   if (c=='"'||c=='\'')&&(cmd.is_empty()||cmd.ends_with(char::is_whitespace)||cmd.ends_with('=')){quote=Some(c);cmd.push(c);continue}
   if c=='|'{out.push((cmd.trim().to_owned(),pipe));cmd.clear();pipe=chars.peek()!=Some(&'|');if !pipe{chars.next();}continue}
  }
  cmd.push(c)
 }
 out.push((cmd.trim().to_owned(),pipe));out
}
fn parse_kv(arg:&str)->(String,String){
 if let Some(c)=super::re(r#"(?s)^key=(?:"([^"]*)"|'([^']*)'|(\S+))\s*(.*)$"#).captures(arg){
  let k=c.get(1).or(c.get(2)).or(c.get(3)).map(|m|m.as_str()).unwrap_or("");
  let v=c.get(4).map(|m|m.as_str().trim()).unwrap_or("");
  return (k.to_owned(),v.to_owned());
 }
 let (k,v)=arg.split_once(char::is_whitespace).unwrap_or((arg,""));
 (k.trim_matches(['"','\'']).to_owned(),v.trim().to_owned())
}
pub fn run(x:&str,m:&mut Macros)->V{
 let mut result=String::new();let mut send=Vec::new();let mut trigger=false;let mut draft=String::new();let mut actions=vec![];
 for(cmd,pipe)in split(x){
  if cmd.is_empty(){continue}
  if !pipe{result.clear()}
  let (name,raw_arg)=cmd.split_once(char::is_whitespace).unwrap_or((&cmd,""));
  m.names.insert("pipe".into(),result.clone());
  let expanded=m.expand(raw_arg.trim(),true);
  let arg=if expanded.is_empty(){result.clone()}else{expanded};
  let (key,val)=parse_kv(&arg);
  let lower=name.trim_start_matches('/').to_lowercase();
  match lower.as_str(){
   "send"|"senda"|"sendas"|"sys"|"narrate"=>{
    let (speaker,body)=if lower=="sendas"{
     if let Some(c)=super::re(r#"(?s)^name=(?:"([^"]*)"|'([^']*)'|(\S+))\s*(.*)$"#).captures(&arg){
      (c.get(1).or(c.get(2)).or(c.get(3)).map(|m|m.as_str().to_owned()).unwrap_or_default(),c.get(4).map(|m|m.as_str().trim().to_owned()).unwrap_or_default())
     }else{(String::new(),arg.clone())}
    }else{(String::new(),arg.clone())};
    let role=match lower.as_str(){"send"|"senda"=>"USER","sendas"=>"ASSISTANT",_=>"SYSTEM"};
    let mut item=json!({"role":role,"content":body});
    if !speaker.is_empty(){item["speaker"]=json!(speaker);}
    send.push(item);
    if lower=="send"{trigger=true;}
    result=body;
   },
   "trigger"|"gen"=>{trigger=true;},
   "input"|"setinput"=>{draft=arg.clone();result=arg;},
   "setvar"|"addvar"|"incvar"|"decvar"|"setglobalvar"=>{
    if !key.is_empty(){
     let old=m.vars.get(&key).map(String::as_str).unwrap_or("");
     result=match lower.as_str(){"addvar"=>add(old,&val),"incvar"=>add(old,"1"),"decvar"=>add(old,"-1"),_=>val};
     m.vars.insert(key,result.clone());
    }
   },
   "getvar"|"getglobalvar"=>{result=m.vars.get(&key).cloned().unwrap_or_default();},
   "flushvar"|"delvar"=>{m.vars.remove(&key);},
   "roll"=>{let spec=if arg.trim().is_empty(){"1d20"}else{arg.trim()};result=roll(spec).unwrap_or(0).to_string();},
   "hide"|"unhide"=>{if let Ok(idx)=arg.trim().parse::<i64>(){actions.push(json!({"command":lower,"index":idx,"hidden":lower=="hide"}));}},
   "echo"|"pass"|"comment"=>{result=arg;},
   _=>{actions.push(json!({"command":name,"value":arg}));}
  }
 }
 json!({"result":result,"send":send,"trigger":trigger,"draft":draft,"actions":actions,"variables":m.vars})
}
pub struct VariableStoreHelper;
impl VariableStoreHelper{pub fn update(base:&mut V,patch:&V,replace:bool){if replace{*base=patch.clone()}else{merge(base,patch)}}}
