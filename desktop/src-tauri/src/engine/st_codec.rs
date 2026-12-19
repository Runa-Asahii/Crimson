
use super::*;
pub fn raw(v:&V)->V{serde_json::from_str::<V>(s(&v["rawExtensionsJson"])).ok().filter(V::is_object).unwrap_or(json!({}))}
pub fn role(v:&V)->&'static str{match s(v).to_lowercase().as_str(){"assistant"|"2"=>"ASSISTANT","user"|"1"=>"USER",_=>match num(v,0){1=>"USER",2=>"ASSISTANT",_=>"SYSTEM"}}}
fn alias(k:&str)->String{match k{"postProcessing"=>"prompt_post_processing","maxContextTokens"=>"openai_max_context","maxResponseTokens"=>"openai_max_tokens","stream"=>"stream_openai","stopStrings"=>"stop_strings","assistantPrefill"=>"assistant_prefill",_=>return re("[A-Z]").replace_all(k,"_$0").to_lowercase()}.into()}
fn convert(def:&V,v:&V)->V{if v.is_null(){return def.clone()}match def{
 V::Bool(_)=>json!(b(v)),V::Number(n) if n.is_i64()||n.is_u64()=>json!(num(v,num(def,0))),V::Number(_)=>json!(v.as_f64().or_else(||s(v).parse().ok()).or(def.as_f64())),V::String(_)=>json!(s(v)),V::Array(_)=>json!(list(v)),_=>v.clone()}}
fn rows(v:&V)->Vec<&V>{if let Some(o)=v.as_object(){o.values().filter(|x|x.is_object()).collect()}else{list(v).iter().filter(|x|x.is_object()).collect()}}
fn marker_for_id(id:&str)->&'static str{
 match id.to_lowercase().as_str(){
  "main"=>"MAIN","worldinfobefore"=>"WORLD_INFO_BEFORE","personadescription"=>"PERSONA",
  "chardescription"=>"CHAR_DESCRIPTION","charpersonality"=>"CHAR_PERSONALITY","scenario"=>"SCENARIO",
  "worldinfoafter"=>"WORLD_INFO_AFTER","dialogueexamples"=>"DIALOGUE_EXAMPLES","chathistory"=>"CHAT_HISTORY",
  "nsfw"|"jailbreak"=>"NSFW_AUXILIARY","post_history_instructions"|"posthistory"=>"POST_HISTORY",
  _=>"NONE",
 }
}
pub fn preset(o:&V)->V{
 let mut p=db::seeds::preset(false);p["name"]=json!(o["name"].as_str().unwrap_or("导入预设"));p["isDefault"]=json!(false);p["rawExtensionsJson"]=json!(o.to_string());
 for(k,x)in p["generationSettings"].as_object_mut().unwrap(){let v=o.get(alias(k)).or_else(||o.get(k)).or_else(||o["generationSettings"].get(k)).unwrap_or(&V::Null);
 if k=="postProcessing"&&!v.is_null(){*x=json!(match s(v).to_lowercase().replace('-',"_").as_str(){""|"none"=>"NONE","merge"|"merge_tools"|"merge_consecutive"=>"MERGE_CONSECUTIVE","strict"|"strict_tools"=>"STRICT","single"|"single_user"=>"SINGLE_USER",_=>"SEMI_STRICT"})}else{*x=convert(x,v)}}
 let groups=rows(&o["prompt_order"]);let order=groups.iter().find(|x|num(&x["character_id"],0)==100001).or_else(||groups.last()).map(|v|list(&v["order"])).unwrap_or_default();
 let mut blocks=vec![];let mut seen_ids=HashSet::new();
 for x in rows(&o["prompts"]){let id=s(&x["identifier"]);if id.is_empty(){continue}seen_ids.insert(id.to_owned());
 let default=list(&p["blocks"]).iter().find(|v|s(&v["identifier"])==id);
 let item=order.iter().find(|v|s(&v["identifier"])==id);
 let mut block=default.cloned().unwrap_or_else(||json!(models::PromptBlock::default()));
 for k in ["identifier","name","content"]{if x[k].is_string(){block[k]=x[k].clone()}}
 let m=marker_for_id(id);if m!="NONE"{block["marker"]=json!(m);}
 let enabled=if order.is_empty(){if x.get("enabled").is_some(){b(&x["enabled"])}else{true}}else{item.is_some_and(|v|if v.get("enabled").is_some(){b(&v["enabled"])}else{true})};
 merge(&mut block,&json!({"enabled":enabled,"role":role(&x["role"]),"injectionDepth":num(&x["injection_depth"],4),"injectionPosition":if num(&x["injection_position"],0)==1{"IN_CHAT_DEPTH"}else{"RELATIVE"},"forbidOverrides":b(&x["forbid_overrides"])}));blocks.push(block)
 }
 for item in order{
  let id=s(&item["identifier"]);if id.is_empty()||seen_ids.contains(id){continue}seen_ids.insert(id.to_owned());
  if let Some(default)=list(&p["blocks"]).iter().find(|v|s(&v["identifier"])==id){
   let mut block=default.clone();
   block["enabled"]=json!(if item.get("enabled").is_some(){b(&item["enabled"])}else{true});
   blocks.push(block);
  }
 }
 if !blocks.is_empty(){blocks.sort_by_key(|v|order.iter().position(|x|x["identifier"]==v["identifier"]).unwrap_or(usize::MAX));p["blocks"]=json!(blocks)}
 p
}
const POS:[&str;7]=["BEFORE_CHAR","AFTER_CHAR","BEFORE_AN","AFTER_AN","AT_DEPTH","BEFORE_EM","AFTER_EM"];
const LOGIC:[&str;4]=["AND_ANY","NOT_ALL","NOT_ANY","AND_ALL"];
const PL:[&str;7]=["","USER_INPUT","AI_OUTPUT","","","WORLD_INFO","REASONING"];
pub fn lore(o:&V)->V{
 let mut book=fill("Lorebook",json!({"id":uid(),"name":o["name"].as_str().unwrap_or("世界书"),"description":s(&o["description"]),"updatedAt":now(),"rawExtensionsJson":o.to_string()}));
 for k in ["recursiveScanning","tokenBudget","scanDepth","maxRecursionSteps"]{book[k]=convert(&book[k],o.get(k).unwrap_or(&o[alias(k)]))}
 let mut entries=vec![];
 let keyed:Vec<(Option<i64>,&V)>=if let Some(map)=o["entries"].as_object(){
  map.iter().filter(|(_,x)|x.is_object()).map(|(k,x)|(k.parse::<i64>().ok(),x)).collect()
 }else{list(&o["entries"]).iter().filter(|x|x.is_object()).map(|x|(None,x)).collect()};
 for(i,(map_uid,x))in keyed.into_iter().enumerate(){
 let mut a=x.clone();
 if let Some(ext)=x["extensions"].as_object(){
  let filtered:serde_json::Map<String,V>=ext.iter().filter(|(_,v)|!v.is_null()).map(|(k,v)|(k.clone(),v.clone())).collect();
  merge(&mut a,&V::Object(filtered));
 }
 let mut e=json!(models::LoreEntry::default());
 for(k,v)in e.as_object_mut().unwrap(){*v=convert(v,a.get(k).unwrap_or(&a[alias(k)]))}
 for(k,n)in [("keys","key"),("secondaryKeys","keysecondary")]{if a.get(n).is_some()&&!list(&a[n]).is_empty(){e[k]=convert(&e[k],&a[n])}}
 if a.get("insertion_order").is_some()&&!a["insertion_order"].is_null(){e["order"]=convert(&e["order"],&a["insertion_order"])}
 let fallback_uid=map_uid.unwrap_or(i as i64);
 e["uid"]=json!(num(&a["uid"],num(&a["id"],fallback_uid)));
 e["enabled"]=json!(!b(&a["disable"])&&(a.get("enabled").is_none()||b(&a["enabled"])));
 e["position"]=json!(POS.iter().find(|p|p.eq_ignore_ascii_case(s(&a["position"]))).copied().unwrap_or(POS[num(&a["position"],0).clamp(0,6)as usize]));
 e["selectiveLogic"]=json!(LOGIC.iter().find(|p|p.eq_ignore_ascii_case(s(&a["selectiveLogic"]))).copied().unwrap_or(LOGIC[num(&a["selectiveLogic"],0).clamp(0,3)as usize]));
 e["role"]=json!(role(&a["role"]));
 let sd_raw=if a.get("scanDepth").is_some()&&!a["scanDepth"].is_null(){&a["scanDepth"]}else{&a["scan_depth"]};
 e["scanDepth"]=json!((num(sd_raw,-1)>=0).then(||num(sd_raw,0)));
 let use_prob=a.get("useProbability").and_then(V::as_bool).or_else(||a.get("use_probability").and_then(V::as_bool));
 if use_prob==Some(false){e["probability"]=json!(100);}
 entries.push(e)}
 book["entries"]=json!(entries);book
}
pub fn script(o:&V,scope:V)->V{
 let mut r=json!(models::RegexScript::default());r["markdownOnly"]=json!(false);
 for(k,v)in r.as_object_mut().unwrap(){if let Some(raw_v)=o.get(k).filter(|x|!x.is_null()){*v=convert(v,raw_v)}}
 r["id"]=json!(uid());r["scopedCharacterId"]=scope;r["rawExtensionsJson"]=json!(o.to_string());
 for k in ["minDepth","maxDepth"]{r[k]=json!((num(&o[k],-1)>=0).then(||num(&o[k],0)))}
 if !list(&o["placement"]).is_empty(){r["placement"]=json!(list(&o["placement"]).iter().map(|x|PL.get(num(x,-1)as usize).copied().unwrap_or(s(x))).filter(|x|!x.is_empty()&&PL.contains(x)).collect::<Vec<_>>())}
 r
}
pub fn export(k:&str,v:&V)->V{
 let mut o=raw(v);if !v["name"].is_null(){o["name"]=v["name"].clone();}
 match k{
 "scripts"=>{merge(&mut o,v);if let Some(m)=o.as_object_mut(){m.remove("rawExtensionsJson");m.remove("scopedCharacterId");}o["placement"]=json!(list(&v["placement"]).iter().filter_map(|x|PL.iter().position(|p|p==&s(x))).collect::<Vec<_>>())},
 "books"=>{let mut entries=vec![];let existing_uids:HashSet<i64>=list(&v["entries"]).iter().filter_map(|e|e["uid"].as_i64()).collect();let mut seen_uids=HashSet::new();let mut next_uid=0i64;
 for e in list(&v["entries"]){
  let raw_uid=num(&e["uid"],next_uid);
  let mut uid_val=if !seen_uids.contains(&raw_uid){raw_uid}else{next_uid};
  while seen_uids.contains(&uid_val)||(uid_val!=raw_uid&&existing_uids.contains(&uid_val)){uid_val=if uid_val==i64::MAX{0}else{uid_val+1};}
  seen_uids.insert(uid_val);next_uid=if uid_val==i64::MAX{0}else{uid_val+1};
  let mut x=rows(&o["entries"]).into_iter().find(|y|y["uid"]==e["uid"]||y["id"]==e["uid"]).cloned().unwrap_or(json!({}));
  merge(&mut x,e);
  if e["scanDepth"].is_null(){if let Some(m)=x.as_object_mut(){m.remove("scan_depth");}}else{x["scan_depth"]=e["scanDepth"].clone();}
  if num(&e["probability"],100)<100{x["useProbability"]=json!(true);x["use_probability"]=json!(true);}
  let role_int=match s(&e["role"]){"USER"=>1,"ASSISTANT"=>2,_=>0};
  merge(&mut x,&json!({"uid":uid_val,"id":uid_val,"key":e["keys"],"keysecondary":e["secondaryKeys"],"disable":!b(&e["enabled"]),"insertion_order":e["order"],"position":POS.iter().position(|p|p==&s(&e["position"])),"selectiveLogic":LOGIC.iter().position(|p|p==&s(&e["selectiveLogic"])),"role":role_int}));
  let x_vals=x.clone();
  if let (Some(ext),Some(xo))=(x["extensions"].as_object_mut(),x_vals.as_object()){
   if e["scanDepth"].is_null(){ext.remove("scan_depth");}else if ext.contains_key("scan_depth"){ext.insert("scan_depth".into(),e["scanDepth"].clone());}
   for(ek,ev)in xo{if ek!="extensions"&&ext.contains_key(ek){ext.insert(ek.clone(),ev.clone());}}
  }
  entries.push(x)
 }o["entries"]=json!(entries);for key in ["description","tokenBudget","scanDepth","recursiveScanning","maxRecursionSteps"]{o[key]=v[key].clone();let snake=alias(key);if snake!=key{o[snake]=v[key].clone();}}},
 _=>{if let Some(map)=v["generationSettings"].as_object(){for(key,val)in map{o[alias(key)]=if key=="postProcessing"{json!(match s(val){"SINGLE_USER"=>"single","STRICT"=>"strict","SEMI_STRICT"=>"semi","MERGE_CONSECUTIVE"=>"merge",_=>"none"})}else{val.clone()}}}
 let mut prompts=vec![];let mut order=vec![];for p in list(&v["blocks"]){let mut x=rows(&o["prompts"]).into_iter().find(|y|y["identifier"]==p["identifier"]).cloned().unwrap_or(json!({}));merge(&mut x,&json!({"identifier":p["identifier"],"name":p["name"],"content":p["content"],"role":s(&p["role"]).to_lowercase(),"marker":p["marker"]!="NONE","injection_depth":p["injectionDepth"],"injection_position":(p["injectionPosition"]=="IN_CHAT_DEPTH")as i32,"forbid_overrides":p["forbidOverrides"]}));prompts.push(x);order.push(json!({"identifier":p["identifier"],"enabled":p["enabled"]}))}
 o["prompts"]=json!(prompts);o["prompt_order"]=json!([{"character_id":100001,"order":order}]);}
 }if o["extensions"].is_null(){o.as_object_mut().unwrap().remove("extensions");}o
}
