use crate::*;

use engine::{*,copilot::*};
pub async fn command(store:&db::Store,op:&str,v:&V)->Result<V>{
 let tool=s(&v["tool"]);let idea=s(&v["idea"]);
 if op=="ai.doctor"{return Ok(json!(doctor(idea)))}
 if op=="ai.card"{return card_codec::import(store,&serde_json::to_vec(&v["result"])?)}
 let d=store.data();let profile=list(&d["profiles"]).iter().find(|x|b(&x["isCopilotDefault"])).unwrap_or_else(||active(&d,"profiles",&V::Null));ensure!(!profile.is_null(),"请先配置模型");
 let text=if op=="ai.text"{idea.into()}else if tool=="错误分析"{
  let safe_err:String=idea.chars().filter(|c|c.is_ascii_alphanumeric()||" _.:/-".contains(*c)).take(64).collect();
  prompt(tool,&format!("错误摘要：{safe_err}\n本地初步判断：{}",doctor(idea)))
 }else{prompt(tool,idea)};
 let result=service::generation::ask(store,profile,&text).await?;
 if op=="ai.text"{return Ok(json!(result))}
 let obj=repair(&result)?;Ok(json!({"result":obj,"diff":diff(&v["old"],&obj)}))
}
