use crate::*;

use rand::Rng;
fn hit(k:&str,x:&str,e:&V)->bool{
 if k.trim().is_empty(){return false}
 let is_literal_rx=k.strip_prefix('/').and_then(|v|v.rsplit_once('/')).is_some_and(|(p,f)|!p.is_empty()&&f.chars().all(|c|"gimsuydv".contains(c)));
 if b(&e["useRegex"])||is_literal_rx{return super::regex_engine::compile(k,!b(&e["caseSensitive"])&&!is_literal_rx).is_ok_and(|(r,_)|r.is_match(x).unwrap_or(false))}
 let mut p=regex::escape(k);
 if b(&e["matchWholeWords"]){let ascii=|c:char|c.is_ascii_alphanumeric()||c=='_';if k.starts_with(ascii){p.insert_str(0,r"(?-u:\b)")}if k.ends_with(ascii){p.push_str(r"(?-u:\b)")}}
 regex::RegexBuilder::new(&p).case_insensitive(!b(&e["caseSensitive"])).build().is_ok_and(|r|r.is_match(x))
}
pub fn scan(book:&V,h:&[String],turn:i64,state:&mut V)->Vec<V>{
 scan_with_context(book,h,"",turn,state)
}
pub fn scan_with_context(book:&V,h:&[String],context:&str,turn:i64,state:&mut V)->Vec<V>{
 let mut es:Vec<(usize,V)>=list(&book["entries"]).iter().cloned().enumerate().collect();
 es.sort_by_key(|(_,e)|(!b(&e["constant"]),std::cmp::Reverse(num(&e["order"],100))));
 let mut seen=HashSet::new();let mut extra=String::new();let mut out=vec![];let budget=num(&book["tokenBudget"],0);let mut used=0;
 let mut uid_counts:HashMap<i64,usize>=HashMap::new();
 for (idx,e) in &es{*uid_counts.entry(num(&e["uid"],*idx as i64)).or_insert(0)+=1;}
 for step in 0..=if b(&book["recursiveScanning"]){num(&book["maxRecursionSteps"],3).clamp(0,32)}else{0}{
 let length=extra.len();let prev=extra.clone();
 for (idx,e) in &es{
  let seen_key=format!("{}#{idx}",s(&book["id"]));
  let uid_num=num(&e["uid"],*idx as i64);
  let state_key=if uid_counts.get(&uid_num).copied().unwrap_or(0)>1{format!("{}/{uid_num}#{idx}",s(&book["id"]))}else{format!("{}/{uid_num}",s(&book["id"]))};
  if seen.contains(&seen_key)||e["enabled"]==false||turn<num(&e["delay"],0)||step>0&&b(&e["excludeRecursion"]){continue}
  let sticky=num(&e["sticky"],0);let cooldown=num(&e["cooldown"],0);let age=turn-num(&state[&state_key],-1000000);
  if age<0{if let Some(o)=state.as_object_mut(){o.remove(&state_key);}}
  let forced=(1..=sticky).contains(&age);if !forced&&(1..=sticky+cooldown).contains(&age){continue}
  let depth=num(&e["scanDepth"],num(&book["scanDepth"],4)).max(0)as usize;
  let hist_slice=h[h.len().saturating_sub(depth)..].join("\n");
  let text=if context.is_empty(){format!("{hist_slice}\n{prev}")}else{format!("{context}\n{hist_slice}\n{prev}")};
  let matches=|v:&V|hit(s(v),&text,e);
  if !forced&&!b(&e["constant"]){
   if !list(&e["keys"]).iter().any(matches){continue}
   let sec:Vec<&V>=list(&e["secondaryKeys"]).iter().filter(|v|!s(v).trim().is_empty()).collect();
   if b(&e["selective"])&&!sec.is_empty()&&!match s(&e["selectiveLogic"]){"NOT_ALL"=>!sec.iter().copied().all(matches),"AND_ALL"=>sec.iter().copied().all(matches),"NOT_ANY"=>!sec.iter().copied().any(matches),_=>sec.iter().copied().any(matches)}{continue}
  }
  seen.insert(seen_key);
  if !forced&&rand::thread_rng().gen_range(0..100)>=num(&e["probability"],100){continue}
  let cost=super::token_estimator::estimate(s(&e["content"]));if budget>0&&cost+used>budget{continue}used+=cost;
  if !forced&&(sticky>0||cooldown>0){state[state_key]=json!(turn)}
  if !b(&e["preventRecursion"]){extra.push('\n');extra.push_str(s(&e["content"]))}out.push(e.clone())
 }if length==extra.len(){break}
 }out.sort_by_key(|e|std::cmp::Reverse(num(&e["order"],100)));out
}
