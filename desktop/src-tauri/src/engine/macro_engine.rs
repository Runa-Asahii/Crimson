use crate::*;

use super::re;
use rand::{Rng,seq::SliceRandom};
use rust_decimal::Decimal;
pub fn add(x:&str,y:&str)->String{
 match (x.trim().parse::<Decimal>(),y.trim().parse::<Decimal>()){
  (Ok(a),Ok(b))=>a.saturating_add(b).normalize().to_string(),
  _ if x.trim().is_empty()=>y.trim().parse::<Decimal>().map(|d|d.normalize().to_string()).unwrap_or_else(|_|y.to_owned()),
  _=>format!("{x}{y}"),
 }
}
pub fn roll(x:&str)->Option<i64>{let c=re(r"(?i)^(\d*)d(\d+)([+-]\d+)?$").captures(x.trim())?;let n=if c[1].is_empty(){1}else{c[1].parse::<usize>().ok()?};let d=c[2].parse::<i64>().ok()?;if n>1000||!(1..=1_000_000).contains(&d){return None}
 let mut r=rand::thread_rng();Some((0..n).map(|_|r.gen_range(1..=d)).sum::<i64>().saturating_add(c.get(3).and_then(|m|m.as_str().parse().ok()).unwrap_or(0)))}
#[derive(Default,Clone)]
pub struct Macros{pub names:HashMap<String,String>,pub vars:BTreeMap<String,String>}
impl Macros{
pub fn expand(&mut self,x:&str,allow_mutation:bool)->String{self.resolve(x,allow_mutation,false)}
pub fn resolve(&mut self,x:&str,write:bool,escape:bool)->String{
 if !x.contains("{{"){return x.into()}
 let mut text=re(r"(?s)\{\{//.*?\}\}").replace_all(x,"").into_owned();
 for _ in 0..3{
 if text.contains("{{"){text=re(r"(?i)\s*\{\{trim\}\}\s*").replace_all(&text,"").into_owned();}
 text=re(r"\{\{([^{}]*?)\}\}").replace_all(&text,|c:&regex::Captures|{
 let t=c[1].trim();let mut a=t.split("::");let op_raw=a.next().unwrap_or("").trim();let op=op_raw.to_lowercase();let rest=a.collect::<Vec<_>>();let key=rest.first().copied().unwrap_or("").trim();let val=rest.get(1..).unwrap_or_default().join("::");let old=self.vars.get(key).cloned().unwrap_or_default();
 let value=match op.as_str(){
 "getvar"|"getglobalvar"=>old,
 "setvar"|"setglobalvar"|"addvar"|"incvar"|"decvar"=>{
  if !write||key.is_empty(){return String::new()}
  let v=match op.as_str(){"addvar"=>add(&old,&val),"incvar"=>add(&old,"1"),"decvar"=>add(&old,"-1"),_=>val};
  self.vars.insert(key.into(),v);String::new()
 },
 "random"|"pick"=>{if !write{return c[0].to_owned()}let opts:Vec<&str>=rest.iter().map(|s|s.trim()).filter(|s|!s.is_empty()).collect();opts.choose(&mut rand::thread_rng()).copied().unwrap_or("").to_owned()},
 "time"|"date"|"weekday"|"isotime"|"isodate"=>{
  let dt=chrono::Local::now();
  match op.as_str(){
   "date"|"isodate"=>dt.format("%Y-%m-%d").to_string(),
   "time"=>dt.format("%H:%M").to_string(),
   "weekday"=>match dt.format("%u").to_string().as_str(){"1"=>"星期一","2"=>"星期二","3"=>"星期三","4"=>"星期四","5"=>"星期五","6"=>"星期六",_=>"星期日"}.into(),
   _=>dt.format("%H:%M:%S").to_string(),
  }
 },
 _ if op.starts_with("//")=>String::new(),
 "roll"=>{if !write{return c[0].to_owned()}roll(key).map(|n|n.to_string()).unwrap_or_else(||c[0].to_owned())},
 _ if op.starts_with("roll:")=>{if !write{return c[0].to_owned()}roll(op_raw[5..].trim_start_matches(':')).map(|n|n.to_string()).unwrap_or_else(||c[0].to_owned())},
 _=>if let Some(v)=self.names.get(&op){v.clone()}else{return c[0].to_owned()}
 };if escape{regex::escape(&value)}else{value}
 }).into_owned();if !text.contains("{{"){break}
 }text
}}
pub struct DisplayMacroExpander;
impl DisplayMacroExpander{
 pub fn preview(raw:&str)->String{let mut t=raw.to_owned();for tag in ["script","style","options","draw","think"]{t=re(&format!("(?is)<{tag}\\b[^>]*>.*?</{tag}\\s*>")).replace_all(&t,"").into_owned()}
 re(r"(?s)<[^>]+>|\{\{.*?\}\}").replace_all(&t,"").split_whitespace().collect::<Vec<_>>().join(" ")}
}
