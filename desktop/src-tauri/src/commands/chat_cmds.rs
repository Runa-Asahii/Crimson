use crate::*;

use engine::{*,prompt_pipeline::*};
pub fn save_vars(d:&mut V,id:&V,vars:&V)->Result<()>{
 let m=vars.as_object().context("无效变量")?;let rows=d["variables"].as_array_mut().context("变量")?;rows.retain(|v|v["chatId"]!=*id);
 for(k,val)in m{rows.push(json!({"chatId":id,"key":k,"value":val.as_str().map(str::to_owned).unwrap_or_else(||val.to_string())}))}Ok(())
}
pub fn merge_vars(d:&mut V,id:&V,before:&V,after:&V)->Result<()>{
 let b=before.as_object().context("无效变量")?;
 let a=after.as_object().context("无效变量")?;
 let rows=d["variables"].as_array_mut().context("变量")?;
 let mut removed=HashSet::new();
 for k in b.keys(){if !a.contains_key(k){removed.insert(k.clone());}}
 if !removed.is_empty(){rows.retain(|v|!(v["chatId"]==*id&&removed.contains(s(&v["key"]))));}
 for(k,val)in a{
  if b.get(k)==Some(val){continue}
  let encoded=val.as_str().map(str::to_owned).unwrap_or_else(||val.to_string());
  if let Some(row)=rows.iter_mut().find(|v|v["chatId"]==*id&&s(&v["key"])==k){row["value"]=json!(encoded);}
  else{rows.push(json!({"chatId":id,"key":k,"value":encoded}));}
 }
 Ok(())
}
pub fn append(d:&mut V,c:&mut V,role:&str,text:&str,images:&V,extra:&V)->Result<V>{
 let card=find(d,"cards",&c["characterId"]);
 let pid=if !c["activePersonaId"].is_null(){&c["activePersonaId"]}else{&card["defaultPersonaId"]};
 let user=active(d,"personas",pid);
 let name=match role{"USER"=>s(&user["name"]),"ASSISTANT"=>s(&card["name"]),_=>"旁白"};
 let speaker_card_id=if role=="ASSISTANT"{card["id"].clone()}else{V::Null};
 let order=list(&d["nodes"]).iter().filter(|v|v["chatId"]==c["id"]&&v["parentId"]==c["activeLeafNodeId"]).map(|v|num(&v["siblingOrder"],0)).max().unwrap_or(-1)+1;
 let mut n=fill("MessageNode",json!({"id":uid(),"parentId":c["activeLeafNodeId"],"siblingOrder":order,"chatId":c["id"],"role":role,"speakerName":name,"speakerCharacterId":speaker_card_id,"content":text,"imagePaths":list(images),"createdAt":now(),"updatedAt":now(),"tokenCount":token_estimator::estimate(text)}));
 merge(&mut n,extra);c["activeLeafNodeId"]=n["id"].clone();c["updatedAt"]=json!(now());
 if role=="USER"{c["draftText"]=json!("");}
 db::put(d,"nodes",n.clone())?;db::put(d,"chats",c.clone())?;Ok(n)
}
pub fn command(store:&db::Store,op:&str,v:&V)->Result<V>{
 let id=&v["id"];let text=s(&v["text"]);
 if op=="chat.render"{return store.read(|d|{let c=find(d,"chats",id);let card=find(d,"cards",v.get("card").unwrap_or(&c["characterId"]));let mut m=macros(d,c);m.names.insert("char".into(),s(&card["name"]).into());
 let expanded=m.expand(text,false);let out=regex_engine::run(d,card,match s(&v["role"]){"USER"=>"USER_INPUT","REASONING"=>"REASONING",_=>"AI_OUTPUT"},&expanded,num(&v["depth"],0),false,&mut m);
 let mut obj=regex_engine::split(&out);obj["parts"]=json!(frontend_extractor::extract(s(&obj["text"])));Ok(obj)})}
 if op=="chat.inspect"{return store.read(|d|Ok(assemble(d,find(d,"chats",id),&store.injections.lock())["inspection"].clone()))}
 if op=="chat.rag"{
  let d=store.data();let c=find(&d,"chats",id);let vc=&d["prefs"]["vectorConfig"];
  let h=chain(&d,c);
  let mut docs:Vec<String>=h.iter().filter(|n|!b(&n["isHidden"])).map(|n|s(&regex_engine::split(s(&n["content"]))["text"]).to_owned()).collect();
  let protect=num(&vc["protectRecentMessages"],6).max(0) as usize;
  docs.truncate(docs.len().saturating_sub(protect));
  docs.extend(list(&c["vectorExtraDocs"]).iter().map(|x|s(x).to_owned()));
  docs.extend(list(&d["memories"]).iter().filter(|x|x["chatId"]==*id).map(|x|s(&x["text"]).to_owned()));
  let hits=vector_memory::recall(text,&docs,num(&vc["topK"],3).max(1) as usize,vc["minScore"].as_f64().unwrap_or(0.12));
  return Ok(json!(hits));
 }
 store.edit(|d|{
 let mut c=find(d,"chats",id).clone();
 if op=="chat.begin"||op=="chat.greeting"{
 let card=find(d,"cards",if op=="chat.begin"{id}else{&c["characterId"]}).clone();ensure!(card.is_object());
 let i=num(&v["index"],0).max(0) as usize;
 if op=="chat.begin"{c=fill("ChatSession",json!({"id":uid(),"characterId":card["id"],"activeConnectionId":card["defaultConnectionId"],"activePersonaId":card["defaultPersonaId"],"activePresetId":card["defaultPresetId"],"createdAt":now(),"updatedAt":now()}));if v["config"].is_object(){merge(&mut c,&v["config"])}}
 c["title"]=json!(card["greetingTitles"][i.to_string()].as_str().unwrap_or(s(&card["name"])));
 let prev=list(&d["nodes"]).iter().find(|x|x["chatId"]==c["id"]&&x["parentId"].is_null()&&num(&x["siblingOrder"],0)==i as i64&&x["deletedAt"].is_null()).cloned();
 if let Some(n)=prev{c["activeLeafNodeId"]=n["id"].clone()}else{
 c["activeLeafNodeId"]=V::Null;let mut m=macros(d,&c);
 let greeting=m.expand(if i==0{s(&card["firstMessage"])}else{s(&card["alternateGreetings"][i-1])},true);
 if !greeting.trim().is_empty(){append(d,&mut c,"ASSISTANT",&greeting,&V::Null,&json!({"siblingOrder":i}))?;}
 save_vars(d,&c["id"],&json!(m.vars))?;}
 }else{
 ensure!(c.is_object(),"存档不存在");let mut m=macros(d,&c);
 match op{
 "chat.append"=>{let text=m.expand(text,true);save_vars(d,id,&json!(m.vars))?;append(d,&mut c,v["role"].as_str().unwrap_or("USER"),&text,&v["images"],&V::Null)?;},
 "chat.slash"=>{
  let r=slash_command::run(text,&mut m);save_vars(d,id,&r["variables"])?;
  for x in list(&r["send"]){
   let extra=if !s(&x["speaker"]).is_empty(){json!({"speakerName":x["speaker"]})}else{V::Null};
   append(d,&mut c,s(&x["role"]),s(&x["content"]),&V::Null,&extra)?;
  }
  for act in list(&r["actions"]){
   if matches!(s(&act["command"]),"hide"|"unhide"){
    let h=chain(d,&c);
    if let Some(target)=h.get(num(&act["index"],-1) as usize){
     let mut node=target.clone();node["isHidden"]=act["hidden"].clone();node["updatedAt"]=json!(now());
     db::put(d,"nodes",node)?;
    }
   }
  }
  if !s(&r["draft"]).is_empty(){c["draftText"]=r["draft"].clone();db::put(d,"chats",c.clone())?;}
  return Ok(r)
 },
 "chat.vars"=>{let mut vars=json!(m.vars);if let Some(obj)=vars.as_object_mut(){for x in obj.values_mut(){if let Ok(v)=serde_json::from_str::<V>(s(x)){if v.is_object()||v.is_array(){*x=v}}}}
 slash_command::VariableStoreHelper::update(&mut vars,&v["vars"],b(&v["replace"]));save_vars(d,id,&vars)?;return Ok(vars)},
 "chat.branch"=>{let n=find(d,"nodes",&v["node"]);ensure!(n["chatId"]==*id);c["activeLeafNodeId"]=n["id"].clone();},
 "chat.bookmark"=>{db::put(d,"bookmarks",json!({"id":uid(),"chatId":id,"title":text,"leafNodeId":c["activeLeafNodeId"],"createdAt":now()}))?},
 "chat.remove"=>{let n=find(d,"nodes",&v["node"]).clone();ensure!(n["chatId"]==*id);
 let mut marked=HashSet::from([n["id"].clone()]);
 if b(&v["after"]){
  let mut children:HashMap<String,Vec<V>>=HashMap::new();
  for x in list(&d["nodes"]).iter().filter(|x|x["chatId"]==*id){
   if let Some(pid)=x["parentId"].as_str(){children.entry(pid.to_owned()).or_default().push(x["id"].clone());}
  }
  let mut queue:Vec<V>=vec![n["id"].clone()];
  while let Some(cur)=queue.pop(){
   if let Some(cs)=cur.as_str().and_then(|k|children.get(k)){
    for cid in cs{if marked.insert(cid.clone()){queue.push(cid.clone());}}
   }
  }
  marked.remove(&n["id"]);c["activeLeafNodeId"]=n["id"].clone()
 }
 let mut next_order=list(&d["nodes"]).iter().filter(|x|x["chatId"]==*id&&x["parentId"]==n["parentId"]).map(|x|num(&x["siblingOrder"],0)).max().unwrap_or(-1);
 let ts=now();
 for x in d["nodes"].as_array_mut().unwrap(){if marked.contains(&x["id"]){x["deletedAt"]=json!(ts)}else if !b(&v["after"])&&x["parentId"]==n["id"]{next_order+=1;x["parentId"]=n["parentId"].clone();x["siblingOrder"]=json!(next_order);x["updatedAt"]=json!(ts)}}
 if let Some(bms)=d["bookmarks"].as_array_mut(){bms.retain(|bm|!marked.contains(&bm["leafNodeId"]));}
 if c["activeLeafNodeId"]==n["id"]&&!b(&v["after"]){c["activeLeafNodeId"]=n["parentId"].clone()}},
 _=>bail!("未知操作")}}
 if (op=="chat.branch"&&b(&v["latest"]))||op=="chat.greeting"{
  let mut children:HashMap<String,Vec<(V,i64)>>=HashMap::new();
  for n in list(&d["nodes"]).iter().filter(|n|n["chatId"]==c["id"]&&n["deletedAt"].is_null()){
   if let Some(pid)=n["parentId"].as_str(){children.entry(pid.to_owned()).or_default().push((n["id"].clone(),num(&n["updatedAt"],0)));}
  }
  let mut seen=HashSet::new();
  while seen.insert(c["activeLeafNodeId"].clone()){
   if let Some(next)=c["activeLeafNodeId"].as_str().and_then(|k|children.get(k)).and_then(|cs|cs.iter().max_by_key(|(_,ts)|*ts)){
    c["activeLeafNodeId"]=next.0.clone()
   }else{break}
  }
 }
 c["updatedAt"]=json!(now());db::put(d,"chats",c.clone())?;Ok(c["id"].clone())
 })
}
