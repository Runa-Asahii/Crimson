use crate::*;

const STOPWORDS:&[&str]=&[
 "the","and","for","are","but","not","you","all","can","her","was","one","our","out","has","had","his","him","she","who","did","get","may","new","now","old","see","way","its","let","put","say","too","use","that","this","with","from","they","been","have","more","when","will","your","what","some","than","then","them","into","only","over","very","just","like",
 "的","了","在","是","我","有","和","就","不","人","都","一","个","上","也","很","到","说","要","去","你","会","着","没","看","好","自","这","那","里","吗","呢","吧","啊","哦","嗯","把","被","给","让","向","对","于","与","及","等","而","但","却","或","因","为","以","所","她","他","它","们",
];
fn counts(t:&str)->HashMap<String,f64>{
 let mut clean=t.to_owned();
 for tag in ["style","script","options","think"]{clean=super::re(&format!("(?is)<{tag}\\b[^>]*>.*?</{tag}\\s*>")).replace_all(&clean," ").into_owned();}
 clean=super::re(r"</?[A-Za-z][A-Za-z0-9-]*(?:\s+[^<>]*)?/?>").replace_all(&clean," ").into_owned();
 let mut map=HashMap::new();
 for m in super::re(r"[\p{Han}\p{Hiragana}\p{Katakana}\p{Hangul}]+|[a-z0-9]+").find_iter(&clean.to_lowercase()){
  let w=m.as_str();
  if w.is_ascii(){
   if w.len()>=2&&!STOPWORDS.contains(&w){*map.entry(w.into()).or_default()+=1.5;}
  }else{
   let a:Vec<_>=w.chars().collect();
   for ch in &a{let s=ch.to_string();if !STOPWORDS.contains(&s.as_str()){*map.entry(s).or_default()+=0.55;}}
   for part in a.windows(2){*map.entry(part.iter().collect()).or_default()+=2.0;}
  }
 }
 map
}
pub fn recall(query:&str,docs:&[String],k:usize,min:f64)->Vec<String>{
 if docs.is_empty()||k==0{return vec![];}
 let data:Vec<_>=docs.iter().map(|t|counts(t)).collect();let mut df=HashMap::new();for d in &data{for key in d.keys(){*df.entry(key).or_insert(0.)+=1.}}
 let weight=|m:&String|1.+((docs.len()as f64+1.)/(1.+df.get(m).unwrap_or(&0.))).ln();
 let norm=|d:&HashMap<String,f64>|d.iter().map(|(m,n)|(n*weight(m)).powi(2)).sum::<f64>().sqrt().max(1e-12);
 let q=counts(query);if q.is_empty(){return vec![];}
 let qn=norm(&q);let q_total_w:f64=q.keys().map(|m|weight(m)).sum::<f64>().max(1e-12);
 let mut hits:Vec<_>=data.iter().enumerate().map(|(i,d)|{
  if d.is_empty(){return (i,0.0);}
  let dot:f64=d.iter().map(|(m,n)|q.get(m).unwrap_or(&0.)*n*weight(m).powi(2)).sum();
  let cos=dot/(qn*norm(d));
  let matched_w:f64=q.keys().filter(|m|d.contains_key(*m)).map(|m|weight(m)).sum();
  let cov=matched_w/q_total_w;
  (i,0.65*cos+0.35*cov)
 }).filter(|(_,score)|*score>0.&&*score>=min).collect();
 hits.sort_by(|a,b|b.1.total_cmp(&a.1));hits.iter().take(k).map(|(i,_)|docs[*i].clone()).collect()
}
