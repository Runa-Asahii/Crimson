
use super::{*,macro_engine::Macros,token_estimator::estimate};
pub const EXTRA_PRESET_KEY:&str="__br_extra_preset__";
pub fn options_directive(style:&str,custom:&str)->String{
 let c=custom.trim();
 if style=="custom"&&!c.is_empty(){return c.to_owned();}
 match style{
  "tension"=>"选项应侧重角色之间的情感张力、微妙试探、暧昧拉扯与眼神动作呼应，注重心理与氛围层次，避免直白或突兀。",
  "bold"=>"选项应更果断主动，鼓励打破僵局、直面冲突、冒险尝试或制造剧情转折，少给保守退让的选择。",
  "subtle"=>"选项应偏向克制细腻的观察、试探套话、言外之意与心理博弈，注重细节和迂回策略。",
  "light"=>"选项应轻松自然，可带有适度幽默吐槽、调侃打趣或温馨日常感，避免沉重说教。",
  _=>"选项应贴合当前剧情并拉开差异，分别覆盖推进事件、情绪互动、细节观察或不同态度。",
 }.to_owned()
}
fn resolve_options_directives(d:&V,prefs:&V)->String{
 static BUILTINS:std::sync::LazyLock<Vec<V>>=std::sync::LazyLock::new(||{
  serde_json::from_str(include_str!("../../../src/data/builtinDirectives.json")).unwrap_or_default()
 });
 let ids:HashSet<String>=list(&prefs["autoOptionsDirectiveIds"]).iter().filter_map(|x|x.as_str().map(|t|t.trim().to_owned())).filter(|t|!t.is_empty()).collect();
 if ids.is_empty(){return String::new();}
 let mut lines:Vec<String>=vec![];
 for item in BUILTINS.iter(){
  if ids.contains(s(&item["id"])){
   let content=s(&item["content"]).trim();
   if !content.is_empty(){lines.push(format!("- {content}"));}
  }
 }
 for q in list(&d["replies"]){
  let qid=format!("qr:{}",s(&q["id"]));
  if ids.contains(&qid){
   let content=s(&q["promptText"]).trim();
   if !content.is_empty(){lines.push(format!("- {content}"));}
  }
 }
 if lines.is_empty(){String::new()}else{format!(" 同时在生成选项时遵循以下指令约束：\n{}\n",lines.join("\n"))}
}
pub fn options_instruction(d:&V,prefs:&V)->String{
 let n=num(&prefs["autoOptionsCount"],3).clamp(2,5);
 let limit=num(&prefs["autoOptionsMaxChars"],14).clamp(8,60);
 let example=(1..=n).map(|i|format!("选项{i}")).collect::<Vec<_>>().join("|");
 let guide=options_directive(s(&prefs["autoOptionsStyle"]),s(&prefs["autoOptionsCustomPrompt"]));
 let extra=resolve_options_directives(d,prefs);
 format!("在回复的最后另起一行附上 {n} 个自然的下一步行动选项（每项不超过 {limit} 字）。{guide}{extra} 严格使用格式：<options>{example}</options>。")
}
pub fn hints_instruction(d:&V,prefs:&V,hist:&str)->String{
 let n=num(&prefs["autoOptionsCount"],3).clamp(2,5);
 let limit=num(&prefs["autoOptionsMaxChars"],14).clamp(8,60);
 let guide=options_directive(s(&prefs["autoOptionsStyle"]),s(&prefs["autoOptionsCustomPrompt"]));
 let extra=resolve_options_directives(d,prefs);
 format!("根据以下最近剧情，提供 {n} 个自然的下一步行动选项（每项不超过 {limit} 字）。{guide}{extra} 只用竖线分隔输出，不要解释：\n{hist}")
}
pub fn macros(d:&V,c:&V)->Macros{
 let card=find(d,"cards",&c["characterId"]);
 let pid=if !c["activePersonaId"].is_null(){&c["activePersonaId"]}else{&card["defaultPersonaId"]};
 let persona=active(d,"personas",pid);let h=chain(d,c);
 let mut m=Macros::default();for(k,v)in [("user",&persona["name"]),("char",&card["name"]),("scenario",&card["scenario"]),("description",&card["description"]),("persona",&persona["description"]),("personality",&card["personality"])]{m.names.insert(k.into(),s(v).to_owned());}
 for(k,role)in [("lastmessage",""),("lastusermessage","USER"),("lastcharmessage","ASSISTANT")]{let t=h.iter().rev().find(|n|!b(&n["isHidden"])&&(role.is_empty()||n["role"]==role)).map(|n|regex_engine::split(s(&n["content"]))).unwrap_or_default();m.names.insert(k.into(),s(&t["text"]).into());}
 for x in list(&d["variables"]).iter().filter(|n|n["chatId"]==c["id"]){m.vars.insert(s(&x["key"]).into(),s(&x["value"]).into());}m
}
pub fn render(ms:&[V],template:&str,prefill:&str)->String{
 let tpl=template.to_lowercase();let t=tpl.as_str();
 let mut result=String::from(match t{"llama-3"=>"<|begin_of_text|>","mistral"=>"<s>","gemma"=>"<bos>",_=>""});
 for m in ms{let role=s(&m["role"]).to_lowercase();let text=s(&m["content"]);let ai=role=="assistant";
 result.push_str(&match t{
 "llama-3"=>format!("<|start_header_id|>{role}<|end_header_id|>\n\n{text}<|eot_id|>"),
 "mistral"=>if ai{format!(" {text}</s>")}else{format!("[INST] {text} [/INST]")},
 "gemma"=>format!("<start_of_turn>{}\n{text}<end_of_turn>\n",if ai{"model"}else{"user"}),
 "alpaca"=>format!("### {}:\n{text}\n\n",if ai{"Response"}else{"Instruction"}),
 "raw"=>format!("{text}\n"),_=>format!("<|im_start|>{role}\n{text}<|im_end|>\n")})}
 result+match t{"llama-3"=>"<|start_header_id|>assistant<|end_header_id|>\n\n","mistral"=>" ","gemma"=>"<start_of_turn>model\n","alpaca"=>"### Response:\n","raw"=>"",_=>"<|im_start|>assistant\n"}+prefill
}
fn msg(role:&str,t:&str)->V{json!({"role":if role.is_empty(){"SYSTEM"}else{role},"content":t,"imagePaths":[],"name":""})}
pub fn post(ms:Vec<V>,mode:&str)->Vec<V>{
 if mode=="NONE"{return ms}let mut out=Vec::<V>::new();let mut started=false;
 for mut m in ms{if mode=="SINGLE_USER"{m["content"]=json!(format!("[{}]: {}",if s(&m["name"]).is_empty(){s(&m["role"])}else{s(&m["name"])},s(&m["content"])));m["role"]=json!("USER")}
 if started&&mode!="MERGE_CONSECUTIVE"&&m["role"]=="SYSTEM"{m["role"]=json!("USER")}
 if !started&&m["role"]=="ASSISTANT"&&mode=="STRICT"{out.push(msg("USER","[Start a new roleplay]"))}
 started|=m["role"]!="SYSTEM";
 if let Some(last)=out.last_mut().filter(|v|v["role"]==m["role"]){last["content"]=json!(format!("{}\n\n{}",s(&last["content"]),s(&m["content"])));last["imagePaths"]=json!([list(&last["imagePaths"]),list(&m["imagePaths"])].concat())}else{out.push(m)}
 }out
}
fn piece(source:&str,role:&str,text:&str)->V{json!({"source":source,"message":msg(role,text),"cropped":false})}
pub fn assemble(d:&V,c:&V,ext:&V)->V{
 let card=find(d,"cards",&c["characterId"]);
 let pid=if !c["activePersonaId"].is_null(){&c["activePersonaId"]}else{&card["defaultPersonaId"]};
 let cid=if !c["activeConnectionId"].is_null(){&c["activeConnectionId"]}else{&card["defaultConnectionId"]};
 let prid=if !c["activePresetId"].is_null(){&c["activePresetId"]}else{&card["defaultPresetId"]};
 let persona=active(d,"personas",pid);let profile=active(d,"profiles",cid);
 let preset=active(d,"presets",prid);let g=&preset["generationSettings"];let prefs=&d["prefs"];let mut m=macros(d,c);
 let h:Vec<_>=chain(d,c).into_iter().filter(|x|!b(&x["isHidden"])).collect();let turn=h.iter().filter(|n|n["role"]=="USER").count()as i64;
 let texts:Vec<_>=h.iter().map(|n|s(&regex_engine::split(s(&n["content"]))["text"]).to_owned()).collect();
 let scan_texts:Vec<_>=texts.iter().map(|t|m.expand(t,false)).collect();
 let card_ctx=[s(&card["description"]),s(&card["personality"]),s(&card["scenario"])].into_iter().filter(|x|!x.is_empty()).map(|x|m.expand(x,false)).collect::<Vec<_>>().join("\n");
 let mut state=c["loreState"].clone();let mut depth:Vec<(i64,V)>=vec![];let mut pieces=vec![];let mut after=vec![];let mut lore:HashMap<String,Vec<V>>=HashMap::new();
 // Always inject pinned memories for this chat (independent of Vector RAG toggle)
 for mem in list(&d["memories"]).iter().filter(|x|x["chatId"]==c["id"]){
  let mt=s(&mem["text"]);if !mt.trim().is_empty(){pieces.push(piece("固定记忆","SYSTEM",mt));}
 }
 let mut lore_hits:Vec<V>=vec![];
 for book in list(&d["books"]){if !(b(&book["isGlobal"])||book["id"]==card["embeddedLorebookId"]||[card,c].iter().any(|x|list(&x["linkedLorebookIds"]).contains(&book["id"]))){continue}
  lore_hits.extend(lorebook_engine::scan_with_context(book,&scan_texts,&card_ctx,turn,&mut state));
 }
 lore_hits.sort_by_key(|e|std::cmp::Reverse(num(&e["order"],100)));
 for e in lore_hits{
  let pos=s(&e["position"]);
  let mut p=piece(s(&e["comment"]),s(&e["role"]),s(&e["content"]));
  p["_placement"]=json!("WORLD_INFO");
  p["_lore_depth"]=json!(if pos=="AT_DEPTH"{num(&e["depth"],4)}else{0});
  if pos=="AT_DEPTH"{depth.push((num(&e["depth"],4),p))}else{lore.entry(pos.into()).or_default().push(p)}
 }
 let sum=&prefs["summarizeConfig"];let mut extras:Vec<_>=ext.as_object().map(|o|o.values().cloned().collect()).unwrap_or_default();
 if b(&sum["enabled"])&&!s(&c["summaryText"]).is_empty(){let mut e=sum.clone();e["key"]=json!("剧情总结");e["value"]=json!(s(&sum["injectionTemplate"]).replace("{{summary}}",s(&c["summaryText"])));extras.push(e)}
 for e in extras{let p=piece(s(&e["key"]),s(&e["role"]),s(&e["value"]));match num(&e["position"],1){2=>pieces.push(p),0=>after.push(p),_=>depth.push((num(&e["depth"],1),p))}}
 let v=&prefs["vectorConfig"];if b(&v["enabled"]){
 let qn=num(&v["queryMessages"],3).max(0) as usize;
 let raw_protect=num(&v["protectRecentMessages"],5).max(0) as usize;
 let protect=if raw_protect>0{raw_protect.max(qn)}else{0};
 let mut docs:Vec<_>=texts.iter().take(texts.len().saturating_sub(protect)).cloned().collect();
 docs.extend(list(&c["vectorExtraDocs"]).iter().map(|x|s(x).to_owned()));
 let query=texts[texts.len().saturating_sub(qn)..].join("\n");
 let hits=vector_memory::recall(&query,&docs,num(&v["topK"],3).max(0) as usize,v["minScore"].as_f64().unwrap_or(0.1));
 if !hits.is_empty(){depth.push((num(&v["depth"],2),piece("向量记忆召回",s(&v["role"]),&s(&v["injectionTemplate"]).replace("{{text}}",&hits.join("\n")))))}}
 depth.push((num(&card["depthPromptDepth"],4),piece("角色深度注释",s(&card["depthPromptRole"]),s(&card["depthPrompt"]))));
 let freq=num(&c["authorNoteFrequency"],1);let ad=num(&c["authorNoteDepth"],4);
 depth.extend(lore.remove("BEFORE_AN").unwrap_or_default().into_iter().map(|p|(ad,p)));
 if freq>0&&turn%freq==0{depth.push((ad,piece("作者注释",s(&c["authorNoteRole"]),s(&c["authorNote"]))))}
 depth.extend(lore.remove("AFTER_AN").unwrap_or_default().into_iter().map(|p|(ad,p)));
 let mut start=None;
 let mut emitted:HashSet<String>=HashSet::new();
 for block in list(&preset["blocks"]).iter().filter(|v|v["enabled"]!=false){
 let marker=s(&block["marker"]);let fallback=s(&block["content"]);let mut orig:Option<&str>=None;let text=match marker{
 "CHAT_HISTORY"=>{start=Some(pieces.len());continue},
 "WORLD_INFO_BEFORE"|"WORLD_INFO_AFTER"=>{pieces.extend(lore.remove(if marker=="WORLD_INFO_BEFORE"{"BEFORE_CHAR"}else{"AFTER_CHAR"}).unwrap_or_default());if marker=="WORLD_INFO_AFTER"{pieces.append(&mut after)}continue},
 "CHAR_DESCRIPTION"=>s(&card["description"]),"CHAR_PERSONALITY"=>s(&card["personality"]),"SCENARIO"=>s(&card["scenario"]),"PERSONA"=>s(&persona["description"]),
 "DIALOGUE_EXAMPLES"=>{pieces.extend(lore.remove("BEFORE_EM").unwrap_or_default());pieces.push(piece(s(&block["name"]),s(&block["role"]),s(&card["mesExample"])));pieces.extend(lore.remove("AFTER_EM").unwrap_or_default());continue},
 "MAIN"|"POST_HISTORY"=>{let x=s(&card[if marker=="MAIN"{"systemPrompt"}else{"postHistoryInstructions"}]);if !b(&block["forbidOverrides"])&&!x.is_empty(){orig=Some(fallback);x}else{fallback}},_=>fallback};
 let trimmed=text.trim();if !trimmed.is_empty(){emitted.insert(trimmed.to_owned());}
 let mut p=piece(s(&block["name"]),s(&block["role"]),text);
 if let Some(ov)=orig{p["_original"]=json!(ov);}
 if block["injectionPosition"]=="IN_CHAT_DEPTH"{depth.push((num(&block["injectionDepth"],4),p))}else{pieces.push(p)}
 }
 let extra_id=m.vars.get(EXTRA_PRESET_KEY).map(|x|x.trim().to_owned()).unwrap_or_default();
 if !extra_id.is_empty()&&extra_id!=s(&preset["id"]){
  let extra=find(d,"presets",&json!(extra_id));
  if extra.is_object(){
   for block in list(&extra["blocks"]).iter().filter(|v|v["enabled"]!=false){
    let marker=s(&block["marker"]);
    if matches!(marker,"CHAT_HISTORY"|"WORLD_INFO_BEFORE"|"WORLD_INFO_AFTER"|"CHAR_DESCRIPTION"|"CHAR_PERSONALITY"|"SCENARIO"|"PERSONA"|"DIALOGUE_EXAMPLES"){continue}
    let text=s(&block["content"]);let trimmed=text.trim();
    if trimmed.is_empty()||!emitted.insert(trimmed.to_owned()){continue}
    let label=format!("叠加预设 · {} · {}",s(&extra["name"]),s(&block["name"]));
    let p=piece(&label,s(&block["role"]),text);
    if block["injectionPosition"]=="IN_CHAT_DEPTH"{depth.push((num(&block["injectionDepth"],4),p))}else{pieces.push(p)}
   }
  }
 }
 let idx_before_hist=start.unwrap_or(pieces.len());
 if !after.is_empty(){let added=after.len();pieces.splice(idx_before_hist..idx_before_hist,after);if let Some(st)=start.as_mut(){*st+=added;}}
 let has=start.is_some();let mut history=vec![];
 for i in 0..=if has{h.len()}else{0}{
 let dist=if has{h.len()-i}else{0};history.extend(depth.iter().filter(|(n,_)|if !has{true}else{(*n).clamp(0,h.len()as i64)as usize==dist}).map(|(_,p)|p.clone()));
 if dist>0{let n=&h[i];let mut p=piece("聊天历史",s(&n["role"]),&texts[i]);p["_hist_dist"]=json!(dist as i64 - 1);p["message"]["imagePaths"]=n["imagePaths"].clone();p["message"]["name"]=n["speakerName"].clone();history.push(p)}
 }
 let idx=start.unwrap_or(pieces.len());pieces.splice(idx..idx,history);
 if c["autoOptionsOverride"].as_bool().unwrap_or(b(&prefs["autoOptionsEnabled"])||b(&g["enableOptionsHintInjection"])){
 pieces.push(piece("行动选项","SYSTEM",&options_instruction(d,prefs)))}
 // Expand macros and run placement regexes in final prompt order (parity with Android PromptPipeline.kt)
 let mut total=0i64;
 pieces.retain_mut(|p|{
  let placement=p["_placement"].as_str().map(str::to_owned);
  let lore_depth=num(&p["_lore_depth"],0);
  let hist_dist=p["_hist_dist"].as_i64();
  let orig=p["_original"].as_str().map(str::to_owned);
  if let Some(o)=p.as_object_mut(){o.remove("_exp");o.remove("_placement");o.remove("_lore_depth");o.remove("_hist_dist");o.remove("_original");}
  let raw=s(&p["message"]["content"]).to_owned();
  let is_hist=hist_dist.is_some();
  if let Some(ov)=orig{m.names.insert("original".into(),ov);}
  let expanded=m.expand(&raw,!is_hist);
  if m.names.contains_key("original"){m.names.remove("original");}
  let t=if let Some(dist)=hist_dist{
   let role=s(&p["message"]["role"]);
   if role=="ASSISTANT"{regex_engine::run(d,card,"AI_OUTPUT",&expanded,dist,true,&mut m)}
   else if role=="USER"{regex_engine::run(d,card,"USER_INPUT",&expanded,dist,true,&mut m)}
   else{expanded}
  }else if placement.as_deref()==Some("WORLD_INFO"){
   regex_engine::run(d,card,"WORLD_INFO",&expanded,lore_depth,true,&mut m)
  }else{expanded};
  p["message"]["content"]=json!(t);let cost=estimate(&t)+4;p["tokens"]=json!(cost);
  let ok=!t.trim().is_empty()||!list(&p["message"]["imagePaths"]).is_empty();if ok{total+=cost}ok
 });
 let pre=m.expand(s(&g["assistantPrefill"]),true);
 total+=estimate(&pre);
 let text_mode=profile["completionMode"]=="TEXT_INSTRUCT"||profile["providerType"]=="KOBOLD_CPP";
 let limit=num(&g["maxContextTokens"],8192)-num(&g["maxResponseTokens"],1024);
 // Only crop chat history messages when over token budget (never crop system/character/lorebook blocks)
 for p in &mut pieces{if total<=limit{break}if p["source"]=="聊天历史"{p["cropped"]=json!(true);total-=num(&p["tokens"],0)}}
 let ms:Vec<_>=pieces.iter().filter(|p|!b(&p["cropped"])).map(|p|p["message"].clone()).collect();
 let mode=s(&g["postProcessing"]);
 let mut ms=post(ms,mode);
 if !text_mode&&!pre.is_empty(){
  if mode!="NONE"&&ms.last().is_some_and(|last|last["role"]=="ASSISTANT"){
   if let Some(last)=ms.last_mut(){
    let cur=s(&last["content"]).to_owned();
    last["content"]=json!(if cur.is_empty(){pre.clone()}else{format!("{cur}\n\n{pre}")});
   }
  }else{
   ms.push(msg("ASSISTANT",&pre));
  }
 }
 let raw=text_mode.then(||render(&ms,s(&profile["instructTemplateId"]),&pre));
 json!({"messages":ms,"rawTextPrompt":raw,"inspection":{"blocks":pieces,"messages":ms,"rawTextPrompt":raw},"updatedVariables":m.vars,"loreState":state})
}
