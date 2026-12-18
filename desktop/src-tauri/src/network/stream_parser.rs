use crate::*;

#[derive(Default)]
pub struct Parser{pub text:String,pub reasoning:String,pending:String,thinking:bool,sse_buf:Vec<String>}
fn has_real_error(v:&V)->Option<String>{
 match &v["error"]{
  V::Null|V::Bool(false)=>None,
  V::String(s) if s.trim().is_empty()=>None,
  V::String(s)=>Some(s.clone()),
  V::Object(m)=>Some(m.get("message").and_then(V::as_str).unwrap_or("模型返回错误").to_owned()),
  other=>Some(other.to_string()),
 }
}
impl Parser{
 pub fn feed(&mut self,t:&str,reason:&str,done:bool){
 self.reasoning.push_str(reason);self.pending.push_str(t);
 loop{let Some(i)=self.pending.find('<')else{let x=std::mem::take(&mut self.pending);self.append(&x);break};
 let x=self.pending.drain(..i).collect::<String>();self.append(&x);
 let lower=self.pending.chars().take(9).collect::<String>().to_ascii_lowercase();
 if lower.starts_with("<think>"){self.thinking=true;self.pending.drain(..7);}
 else if lower.starts_with("</think>"){self.thinking=false;self.pending.drain(..8);}
 else if !done&&("<think>".starts_with(&lower)||"</think>".starts_with(&lower)){break}
 else{self.pending.remove(0);self.append("<")}
 }}
 fn append(&mut self,x:&str){if self.thinking{self.reasoning.push_str(x)}else{self.text.push_str(x)}}
 pub fn event(&mut self,v:&V)->Result<()>{
 if let Some(msg)=has_real_error(v){bail!("模型返回错误: {msg}")}
 let choice=&v["choices"][0];
 for obj in [&choice["delta"],&choice["message"],&v["message"],&v["delta"],&v["content_block"]]{
 let r=["reasoning_content","reasoning","thinking"].iter().find_map(|k|obj[*k].as_str()).unwrap_or("");
 let t=obj["content"].as_str().unwrap_or(s(&obj["text"]));self.feed(t,r,false);
 }
 for array in [&v["candidates"][0]["content"]["parts"],&v["content"]]{for p in list(array){let t=s(&p["text"]);if b(&p["thought"])||p["type"]=="thinking"{self.feed("",p["thinking"].as_str().unwrap_or(t),false)}else{self.feed(t,"",false)}}}
 for t in [&choice["text"],&v["token"],&v["response"],&v["results"][0]["text"]]{if let Some(x)=t.as_str(){self.feed(x,"",false)}}
 Ok(())}
 fn flush_sse(&mut self)->Result<()>{
  if self.sse_buf.is_empty(){return Ok(())}
  let frame=self.sse_buf.join("\n");self.sse_buf.clear();
  let t=frame.trim();
  if t.is_empty()||t=="[DONE]"{return Ok(())}
  if let Ok(v)=serde_json::from_str::<V>(t){self.event(&v)?;}
  Ok(())
 }
 pub fn line(&mut self,line:&[u8])->Result<()>{
  let owned=String::from_utf8_lossy(line);
  let raw=owned.trim_end_matches('\r');
  if raw.trim().is_empty(){return self.flush_sse()}
  if raw.starts_with(':'){return Ok(())}
  if let Some(rest)=raw.strip_prefix("data:"){
   let payload=rest.strip_prefix(' ').unwrap_or(rest);
   let trimmed=payload.trim();
   if !self.sse_buf.is_empty()&&(trimmed=="[DONE]"||trimmed.starts_with('{')||serde_json::from_str::<V>(&self.sse_buf.join("\n")).is_ok()){
    self.flush_sse()?;
   }
   self.sse_buf.push(payload.to_owned());
   if trimmed=="[DONE]"{self.sse_buf.clear();}
   return Ok(());
  }
  if raw.trim_start().starts_with('{'){
   self.flush_sse()?;
   if let Ok(v)=serde_json::from_str::<V>(raw.trim()){self.event(&v)?;}
  }
  Ok(())
 }
 pub fn finish(&mut self)->Result<()>{self.flush_sse()?;self.feed("","",true);Ok(())}
}
