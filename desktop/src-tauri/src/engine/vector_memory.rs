use crate::*;

fn counts(t:&str)->HashMap<String,f64>{
 let mut clean=t.to_owned();
 for tag in ["style","script","options"]{clean=super::re(&format!("(?is)<{tag}\\b[^>]*>.*?</{tag}\\s*>")).replace_all(&clean," ").into_owned();}
 clean=super::re(r"</?[A-Za-z][A-Za-z0-9-]*(?:\s+[^<>]*)?/?>").replace_all(&clean," ").into_owned();
 let mut map=HashMap::new();
 for m in super::re(r"[\p{Han}\p{Hiragana}\p{Katakana}\p{Hangul}]+|[a-z0-9]+").find_iter(&clean.to_lowercase()){
 let w=m.as_str();if w.is_ascii(){if w.len()>=2{*map.entry(w.into()).or_default()+=1.}}else{let a:Vec<_>=w.chars().collect();for ch in &a{*map.entry(ch.to_string()).or_default()+=0.55;}for part in a.windows(2){*map.entry(part.iter().collect()).or_default()+=2.0;}}}
 map}
pub fn recall(query:&str,docs:&[String],k:usize,min:f64)->Vec<String>{
 let data:Vec<_>=docs.iter().map(|t|counts(t)).collect();let mut df=HashMap::new();for d in &data{for key in d.keys(){*df.entry(key).or_insert(0.)+=1.}}
 let weight=|m:&String|1.+((docs.len()as f64+1.)/(1.+df.get(m).unwrap_or(&0.))).ln();
 let norm=|d:&HashMap<String,f64>|d.iter().map(|(m,n)|(n*weight(m)).powi(2)).sum::<f64>().sqrt().max(1e-12);
 let q=counts(query);let qn=norm(&q);
 let mut hits:Vec<_>=data.iter().enumerate().map(|(i,d)|(i,d.iter().map(|(m,n)|q.get(m).unwrap_or(&0.)*n*weight(m).powi(2)).sum::<f64>()/(qn*norm(d)))).filter(|(_,score)|*score>0.&&*score>=min).collect();
 hits.sort_by(|a,b|b.1.total_cmp(&a.1));hits.iter().take(k).map(|(i,_)|docs[*i].clone()).collect()
}
