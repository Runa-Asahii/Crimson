use crate::*;

pub fn import(d:&mut V,card:&V,text:&str)->Result<V>{
 let mut lines=text.trim_start_matches('\u{feff}').lines().filter(|l|!l.trim().is_empty()).map(serde_json::from_str::<V>);
 let first=lines.next().context("缺少对话")??;let headless=first.get("mes").is_some();let meta=if headless{json!({})}else{first.clone()};let id=uid();let mut parent=V::Null;
 let mut rows=vec![];if headless{rows.push(first)}
 for x in lines{rows.push(x?)}
 for row in rows{let mut sw=list(&row["swipes"]).to_vec();if sw.is_empty(){sw.push(row["mes"].clone())}
 let active=num(&row["swipe_id"],0).clamp(0,sw.len()as i64-1)as usize;let mut next=V::Null;
 for(i,item)in sw.iter().enumerate(){let key=uid();let mut reason=&row["swipe_info"][i]["extra"]["reasoning"];if reason.is_null()&&i==active{reason=&row["extra"]["reasoning"]}
 db::put(d,"nodes",json!({"id":key,"chatId":id,"parentId":parent,"siblingOrder":i,"role":if b(&row["is_user"]){"USER"}else if b(&row["is_system"]){"SYSTEM"}else{"ASSISTANT"},"speakerName":s(&row["name"]),"content":s(item),"reasoningContent":reason,"createdAt":now(),"updatedAt":now(),"rawLine":row.to_string()}))?;if i==active{next=json!(key)}}parent=next}
 db::put(d,"chats",json!({"id":id,"characterId":card["id"],"activeLeafNodeId":parent,"title":format!("{} · 导入",s(&card["name"])),"rawMetadata":meta.to_string(),"updatedAt":now(),"createdAt":now()}))?;Ok(json!(id))
}
pub fn export(d:&V,c:&V)->String{
 let card=super::find(d,"cards",&c["characterId"]);
 let pid=if !c["activePersonaId"].is_null(){&c["activePersonaId"]}else{&card["defaultPersonaId"]};
 let user=super::active(d,"personas",pid);
 let mut meta=serde_json::from_str::<V>(s(&c["rawMetadata"])).ok().filter(V::is_object).unwrap_or_else(||json!({}));
 if let Some(o)=meta.as_object_mut(){
  o.entry("user_name").or_insert_with(||json!(s(&user["name"])));
  o.entry("character_name").or_insert_with(||json!(s(&card["name"])));
  o.entry("create_date").or_insert_with(||json!(chrono::Utc::now().to_rfc3339()));
  o.entry("chat_metadata").or_insert_with(||json!({}));
 }
 let mut out=vec![meta.to_string()];
 for n in super::chain(d,c){let mut row=serde_json::from_str::<V>(s(&n["rawLine"])).ok().filter(V::is_object).unwrap_or(json!({}));
 let mut sw:Vec<_>=list(&d["nodes"]).iter().filter(|v|v["chatId"]==c["id"]&&v["parentId"]==n["parentId"]&&v["role"]==n["role"]&&v["deletedAt"].is_null()).collect();sw.sort_by_key(|v|num(&v["siblingOrder"],0));
 let mut info=vec![];for(i,x)in sw.iter().enumerate(){let mut item=row["swipe_info"][i].clone();merge(&mut item,&json!({"extra":{"reasoning":x["reasoningContent"]}}));info.push(item)}
 merge(&mut row,&json!({"mes":n["content"],"name":n["speakerName"],"is_user":n["role"]=="USER","is_system":n["role"]=="SYSTEM","extra":{"reasoning":n["reasoningContent"]},"swipe_id":sw.iter().position(|x|x["id"]==n["id"]),"swipes":sw.iter().map(|v|&v["content"]).collect::<Vec<_>>(),"swipe_info":info}));out.push(row.to_string())
 }out.join("\n")
}
