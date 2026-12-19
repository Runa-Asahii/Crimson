use crate::*;

use engine::{*,prompt_pipeline::*};
use commands::chat_cmds::*;
use network::providers;
use std::sync::atomic::Ordering;
use tauri::Emitter;
pub fn strip_options(raw:&str)->String{
 re(r"(?is)<options\b[^>]*>.*?</options>").replace_all(raw,"").trim_end().to_owned()
}
pub async fn ask(store:&db::Store,p:&V,text:&str)->Result<String>{
 let mut g=json!(models::GenerationSettings::default());g["stream"]=json!(false);
 let ms=json!([{"role":"USER","content":text}]);let raw=(p["completionMode"]=="TEXT_INSTRUCT"||p["providerType"]=="KOBOLD_CPP").then(||render(list(&ms),s(&p["instructTemplateId"]),""));
 let v=providers::complete(&store.root,p,&g,&json!({"messages":ms,"rawTextPrompt":raw}),|_|{}).await?;Ok(s(&v["text"]).to_owned())
}
fn translate(t:&V,text:&str,out:bool)->String{s(&t["promptTemplate"]).replace("{{lang}}",s(&t[if out{"outgoingLanguage"}else{"targetLanguage"}])).replace("{{text}}",text)}
fn summary(d:&V,c:&V)->String{
 let cfg=&d["prefs"]["summarizeConfig"];
 let mut text=String::new();
 if !s(&c["summaryText"]).trim().is_empty(){text.push_str(&format!("[已有前情总结]\n{}\n\n",s(&c["summaryText"])));}
 let hist=chain(d,c).into_iter().filter(|v|!b(&v["isHidden"])).map(|v|{
  let clean=s(&regex_engine::split(s(&v["content"]))["text"]).to_owned();
  format!("{}: {clean}",s(&v["speakerName"]))
 }).collect::<Vec<_>>().join("\n");
 let tail:String=hist.chars().rev().take(12000).collect::<String>().chars().rev().collect();
 text.push_str(&tail);text.push('\n');
 text.push_str(&s(&cfg["promptTemplate"]).replace("{{max}}",&cfg["maxSummaryChars"].to_string()));
 text
}
struct Guard<'a>(&'a db::Store);
impl Drop for Guard<'_>{fn drop(&mut self){self.0.generating.store(false,Ordering::SeqCst)}}
pub async fn command(app:&tauri::AppHandle,store:&db::Store,op:&str,v:&V)->Result<V>{
 if op=="gen.stop"{store.stop.notify_waiters();return Ok(V::Null)}
 let mut stop=std::pin::pin!(store.stop.notified());
 stop.as_mut().enable();
 {let _lock=store.db.lock();ensure!(!store.generating.swap(true,Ordering::SeqCst),"已有回复正在生成")}
 let _guard=Guard(store);
 let partial=Arc::new(parking_lot::Mutex::new((String::new(),String::new(),V::Null,V::Null,String::new())));
 let partial_ref=partial.clone();
 let res=tokio::select!{
  biased;
  _=stop=>{
   let (text,reasoning,leaf_id,profile_id,prefix)=partial_ref.lock().clone();
   if !text.trim().is_empty()&&matches!(op,"gen.send"|"gen.retry"|"gen.continue"){
    let full_text=if op=="gen.continue"&&!prefix.is_empty(){format!("{prefix}{text}")}else{text};
    let id=&v["id"];
    let _=store.edit(|d|{
     let mut ch=find(d,"chats",id).clone();if !ch.is_object(){return Ok(())}
     if !leaf_id.is_null(){ch["activeLeafNodeId"]=leaf_id;}
     let reason_val=if reasoning.trim().is_empty(){V::Null}else{json!(reasoning)};
     let _=append(d,&mut ch,"ASSISTANT",&full_text,&V::Null,&json!({"reasoningContent":reason_val,"modelName":profile_id}));
     Ok(())
    });
   }
   Ok(json!({"cancelled":true}))
  },
  r=generate(app,store,op,v,partial)=>r
 };
 res
}
async fn generate(app:&tauri::AppHandle,store:&db::Store,op:&str,v:&V,partial:Arc<parking_lot::Mutex<(String,String,V,V,String)>>)->Result<V>{
 let id=&v["id"];let mut d=store.data();let mut c=find(&d,"chats",id).clone();ensure!(c.is_object());
 let card=find(&d,"cards",&c["characterId"]).clone();
 let cid=if !c["activeConnectionId"].is_null(){c["activeConnectionId"].clone()}else{card["defaultConnectionId"].clone()};
 let prid=if !c["activePresetId"].is_null(){c["activePresetId"].clone()}else{card["defaultPresetId"].clone()};
 let profile=active(&d,"profiles",&cid).clone();ensure!(profile.is_object(),"请先配置模型");
 let prefs=d["prefs"].clone();let tr=&prefs["translateConfig"];let sum=&prefs["summarizeConfig"];let cap=&prefs["captionConfig"];
 if op=="gen.translate"||op=="gen.summary"{let text=if op=="gen.summary"{summary(&d,&c)}else{translate(tr,s(&v["text"]),false)};
 let reply=ask(store,&profile,&text).await?;return store.edit(|d|{let mut ch=find(d,"chats",id).clone();ensure!(ch.is_object(),"存档不存在");if op=="gen.summary"{ch["summaryText"]=json!(reply);ch["summaryUpToCount"]=json!(chain(d,&ch).iter().filter(|n|!b(&n["isHidden"])).count())}else{ch["translations"][s(&v["node"])]=json!(reply)}
 db::put(d,"chats",ch)?;Ok(json!(reply))})}
 if op=="gen.polish"{
  let raw=s(&v["text"]);ensure!(!raw.trim().is_empty(),"请输入要润色的内容");
  let prompt=format!("请将以下角色扮演玩家输入润色得更具画面感与沉浸感，保持原意、人称与动作语气，只输出润色后的文本：\n{raw}");
  return Ok(json!({"draft":ask(store,&profile,&prompt).await?}));
 }
 if op=="gen.hints"{
  let n=num(&prefs["autoOptionsCount"],3).clamp(2,5);
  let hist=chain(&d,&c).into_iter().rev().take(4).collect::<Vec<_>>().into_iter().rev().map(|x|format!("{}: {}",s(&x["speakerName"]),s(&regex_engine::split(s(&x["content"]))["text"]))).collect::<Vec<_>>().join("\n");
  let prompt=format!("根据以下最近剧情，提供 {n} 个简短自然的下一步行动选项（每项不超过14字），只用竖线分隔输出，不要解释：\n{hist}");
  let raw=ask(store,&profile,&prompt).await?;
  let opts:Vec<String>=raw.split(['|','\n']).map(|x|re(r"^(?:[-*•·]|\d+[.、)）])\s*").replace(x.trim(),"").trim().to_owned()).filter(|x|!x.is_empty()).take(n as usize).collect();
  return Ok(json!({"hints":opts,"options":opts}));
 }
 if op=="gen.retry"{let n=find(&d,"nodes",v.get("node").unwrap_or(&c["activeLeafNodeId"]));ensure!(n["chatId"]==*id);if n["role"]=="ASSISTANT"{c["activeLeafNodeId"]=n["parentId"].clone()}}
 let mut continue_prefix=String::new();
 let mut continue_parent=V::Null;
 if op=="gen.continue"{
  let leaf=find(&d,"nodes",&c["activeLeafNodeId"]);
  if leaf["role"]=="ASSISTANT"{
   continue_prefix=strip_options(s(&leaf["content"]));
   continue_parent=leaf["parentId"].clone();
  }
 }
 if op=="gen.send"{
  let mut m=macros(&d,&c);let before_send_vars=json!(m.vars);let mut text=m.expand(s(&v["text"]),true);
  let mut send_images=v["images"].clone();
  if b(&cap["enabled"])&&!b(&cap["preferNativeVision"])&&!list(&v["images"]).is_empty(){
   let mut captions=vec![];
   for img in list(&v["images"]){
    let cap_msgs=json!([{"role":"USER","content":s(&cap["captionPrompt"]),"imagePaths":[img]}]);
    let mut g_cap=json!(models::GenerationSettings::default());g_cap["stream"]=json!(false);
    if let Ok(r)=providers::complete(&store.root,&profile,&g_cap,&json!({"messages":cap_msgs,"rawTextPrompt":V::Null}),|_|{}).await{
     let desc=s(&r["text"]).trim().to_owned();if !desc.is_empty(){captions.push(format!("[图片描述: {desc}]"));}
    }
   }
   if !captions.is_empty(){if !text.is_empty(){text.push('\n');}text.push_str(&captions.join("\n"));send_images=json!([]);}
  }
  let translated=if b(&tr["enabled"])&&b(&tr["autoTranslateOutgoing"]){ask(store,&profile,&translate(tr,&text,true)).await.ok()}else{None};
  store.edit(|d|{merge_vars(d,id,&before_send_vars,&json!(m.vars))?;let mut ch=find(d,"chats",id).clone();ensure!(ch.is_object(),"存档不存在");let n=append(d,&mut ch,"USER",translated.as_deref().unwrap_or(&text),&send_images,&V::Null)?;
  if translated.is_some(){ch["translations"][s(&n["id"])]=json!(text);db::put(d,"chats",ch.clone())?;}c=ch;Ok(())})?;d=store.data();let _=app.emit("generation",json!({"type":"message_sent","id":id}));
 }
 let g=active(&d,"presets",&prid)["generationSettings"].clone();
 let before_gen_vars=json!(macros(&d,&c).vars);
 let mut a=assemble(&d,&c,&store.injections.lock());
 if op=="gen.impersonate"{
  let mut msgs=list(&a["messages"]).to_vec();
  msgs.push(json!({"role":"USER","content":"[系统指令：请以用户的人设，用第一人称自然地写下一条玩家回复，不要包含解释。]","imagePaths":[],"name":""}));
  let msgs=post(msgs,s(&g["postProcessing"]));
  let text_mode=profile["completionMode"]=="TEXT_INSTRUCT"||profile["providerType"]=="KOBOLD_CPP";
  a["messages"]=json!(msgs);
  if text_mode{a["rawTextPrompt"]=json!(render(list(&a["messages"]),s(&profile["instructTemplateId"]),""));}
 }
 if let Ok((_u,req_body))=providers::payload(&store.root,&profile,&g,&a){
  let raw_p=req_body.to_string();
  let trimmed:String=if raw_p.chars().count()>65_536{format!("{}\n…[已截断以节省本地存储]",raw_p.chars().take(65_536).collect::<String>())}else{raw_p};
  a["inspection"]["payload"]=json!(trimmed);
 }
 let before=chain(&d,&c).iter().filter(|n|!b(&n["isHidden"])).count();
 let target_parent=if op=="gen.continue"&&!continue_prefix.is_empty(){continue_parent.clone()}else{c["activeLeafNodeId"].clone()};
 let mut last_emit:Option<tokio::time::Instant>=None;
 let result=providers::complete(&store.root,&profile,&g,&a,|p|{
  {let mut st=partial.lock();st.0=p.text.clone();st.1=p.reasoning.clone();st.2=target_parent.clone();st.3=profile["modelId"].clone();st.4=continue_prefix.clone();}
  if last_emit.is_none_or(|t|t.elapsed()>=std::time::Duration::from_millis(60)){
   last_emit=Some(tokio::time::Instant::now());
   let _=app.emit("generation",json!({"type":"token","id":id,"text":p.text,"reasoning":p.reasoning}));
  }
 }).await?;
 if op=="gen.impersonate"{return Ok(json!({"draft":result["text"]}))}
 let raw_text=s(&result["text"]);
 let final_text=if op=="gen.continue"&&!continue_prefix.is_empty(){format!("{continue_prefix}{raw_text}")}else{raw_text.to_owned()};
 let translated=if b(&tr["enabled"])&&b(&tr["autoTranslateIncoming"]){ask(store,&profile,&translate(tr,&final_text,false)).await.ok()}else{None};
 let node=store.edit(|d|{
  let mut ch=find(d,"chats",id).clone();ensure!(ch.is_object());ch["activeLeafNodeId"]=target_parent.clone();ch["loreState"]=a["loreState"].clone();merge_vars(d,id,&before_gen_vars,&a["updatedVariables"])?;
  let reason_val=if s(&result["reasoning"]).trim().is_empty(){V::Null}else{result["reasoning"].clone()};
  let n=append(d,&mut ch,"ASSISTANT",&final_text,&V::Null,&json!({"reasoningContent":reason_val,"reasoningDurationMs":result["reasoningMs"],"generationTimeMs":result["duration"],"modelName":profile["modelId"],"inspectionJson":a["inspection"].to_string()}))?;
  if let Some(t)=translated{ch["translations"][s(&n["id"])]=json!(t);db::put(d,"chats",ch.clone())?}
  if !list(&result["disabled"]).is_empty(){
   let mut p=find(d,"profiles",&profile["id"]).clone();
   if p.is_object(){
    if let Some(arr)=p["disabledParameters"].as_array_mut(){
     for item in list(&result["disabled"]){if !arr.contains(item){arr.push(item.clone());}}
     db::put(d,"profiles",p)?;
    }
   }
  }
  Ok(n)
 })?;
 let n=num(&sum["autoEveryTurns"],0);
 if b(&sum["enabled"])&&n>0&&before as i64+1-num(&c["summaryUpToCount"],0)>=2*n{
  let d=store.data();
  let cur_ch=find(&d,"chats",id);
  if cur_ch.is_object(){
   if let Ok(reply)=ask(store,&profile,&summary(&d,cur_ch)).await{
    let vis_count=chain(&d,cur_ch).iter().filter(|x|!b(&x["isHidden"])).count();
    let _=store.edit(|d|{let mut ch=find(d,"chats",id).clone();if !ch.is_object(){return Ok(())}ch["summaryText"]=json!(reply);ch["summaryUpToCount"]=json!(vis_count);db::put(d,"chats",ch)});
   }
  }
 }
 Ok(node)
}

#[cfg(test)]
mod tests{
 use super::*;
 #[test] fn strip_options_keeps_draw_and_body(){
  let src="她轻轻叹了口气。<draw>moonlit balcony</draw>\n<options>回应她|沉默</options>\n";
  let cleaned=strip_options(src);
  assert!(cleaned.contains("她轻轻叹了口气。"));
  assert!(cleaned.contains("<draw>moonlit balcony</draw>"));
  assert!(!cleaned.contains("<options>"));
 }
}
