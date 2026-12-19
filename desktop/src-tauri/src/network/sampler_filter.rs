use crate::*;

pub const FIELDS:[(&str,&str);19]=[("temperature","temperature"),("topP","top_p"),("topK","top_k"),("minP","min_p"),("typicalP","typical_p"),("tfsZ","tfs_z"),("repetitionPenalty","repetition_penalty"),("frequencyPenalty","frequency_penalty"),("presencePenalty","presence_penalty"),("dryMultiplier","dry_multiplier"),("dryBase","dry_base"),("dryAllowedLength","dry_allowed_length"),("xtcProbability","xtc_probability"),("xtcThreshold","xtc_threshold"),("mirostatMode","mirostat_mode"),("mirostatTau","mirostat_tau"),("mirostatEta","mirostat_eta"),("seed","seed"),("stopStrings","stop")];
const ALIASES:[&str;29]=["temperature","top_p","topP","top_k","topK","min_p","typical_p","typical","tfs_z","tfs","repetition_penalty","repeat_penalty","rep_pen","frequency_penalty","frequencyPenalty","presence_penalty","presencePenalty","dry_multiplier","dry_base","dry_allowed_length","xtc_probability","xtc_threshold","mirostat_mode","mirostat","mirostat_tau","mirostat_eta","seed","sampler_seed","stop_sequences"];
fn active_val(k:&str,g:&V)->bool{
 let v=&g[k];if v.is_null(){return false}
 match k{
  "topK"=>num(v,0)>0,
  "minP"=>fnum(v,0.0)>0.0,
  "typicalP"=>fnum(v,1.0)<1.0,
  "tfsZ"=>fnum(v,1.0)<1.0,
  "repetitionPenalty"=>(fnum(v,1.0)-1.0).abs()>1e-6,
  "frequencyPenalty"=>fnum(v,0.0).abs()>1e-6,
  "presencePenalty"=>fnum(v,0.0).abs()>1e-6,
  "dryMultiplier"=>fnum(v,0.0)>0.0,
  "dryBase"|"dryAllowedLength"=>fnum(&g["dryMultiplier"],0.0)>0.0,
  "xtcProbability"=>fnum(v,0.0)>0.0,
  "xtcThreshold"=>fnum(&g["xtcProbability"],0.0)>0.0,
  "mirostatMode"=>num(v,0)>0,
  "mirostatTau"|"mirostatEta"=>num(&g["mirostatMode"],0)>0,
  "seed"=>num(v,-1)>=0,
  "stopStrings"=>list(v).iter().any(|x|!s(x).trim().is_empty()),
  _=>true,
 }
}
pub fn params(p:&V,g:&V)->V{
 let mut out=json!({});
 let provider=s(&p["providerType"]);
 let is_local_oai=provider=="OPENAI_COMPAT"&&(b(&p["localExtensions"])||url::Url::parse(super::endpoint(p)).ok().and_then(|u|u.host_str().map(super::security::private)).unwrap_or(false));
 for(k,name)in FIELDS{
  if !active_val(k,g){continue}
  let ok=match provider{
   "OLLAMA"=>matches!(k,"temperature"|"topP"|"topK"|"minP"|"seed"|"stopStrings"|"repetitionPenalty"|"mirostatMode"|"mirostatTau"|"mirostatEta"|"tfsZ"),
   "CLAUDE"=>matches!(k,"temperature"|"topP"|"topK"|"stopStrings"),
   "GEMINI"=>matches!(k,"temperature"|"topP"|"topK"|"stopStrings"|"seed"|"frequencyPenalty"|"presencePenalty"),
   "KOBOLD_CPP"=>!matches!(k,"frequencyPenalty"|"presencePenalty"),
   "TEXT_GEN_WEBUI"=>true,
   _=>is_local_oai||matches!(k,"temperature"|"topP"|"frequencyPenalty"|"presencePenalty"|"seed"|"stopStrings"),
  };
  if !ok{continue}
  let key=match(provider,k){
   ("GEMINI","stopStrings")=>"stopSequences",
   ("GEMINI",_)=>k,
   ("CLAUDE","stopStrings")=>"stop_sequences",
   ("OLLAMA","repetitionPenalty")=>"repeat_penalty",
   ("OLLAMA","mirostatMode")=>"mirostat",
   ("KOBOLD_CPP","repetitionPenalty")=>"rep_pen",
   ("KOBOLD_CPP","stopStrings")=>"stop_sequence",
   ("KOBOLD_CPP","seed")=>"sampler_seed",
   ("KOBOLD_CPP","typicalP")=>"typical",
   ("KOBOLD_CPP","tfsZ")=>"tfs",
   ("KOBOLD_CPP","mirostatMode")=>"mirostat",
   ("OPENAI_COMPAT","repetitionPenalty") if is_local_oai=>"repeat_penalty",
   ("OPENAI_COMPAT","mirostatMode") if is_local_oai=>"mirostat",
   _=>name,
  };
  if list(&p["disabledParameters"]).iter().any(|v|v==name||v==k||v==key){continue}
  if k=="stopStrings"{
   let stops:Vec<V>=list(&g[k]).iter().filter(|x|!s(x).trim().is_empty()).cloned().collect();
   if !stops.is_empty(){out[key]=V::Array(stops);}
  }else{out[key]=g[k].clone();}
 }
 out
}
pub fn refused(text:&str)->Option<String>{
 if let Ok(v)=serde_json::from_str::<V>(text){
  if let Some(p)=v["error"]["param"].as_str().filter(|x|!x.is_empty()){return Some(p.to_owned())}
  if let Some(loc)=v["detail"][0]["loc"].as_array().and_then(|a|a.last()).and_then(V::as_str).filter(|x|!x.is_empty()){return Some(loc.to_owned())}
 }
 let t=text.to_lowercase();
 if !["unsupported","not supported","unknown","unknown name","invalid","unexpected","not allowed","unrecognized","not permitted","extra_forbidden"].iter().any(|k|t.contains(k)){return None}
 ALIASES.iter().chain(["stop","stopSequences","stop_sequence"].iter()).filter(|name|engine::re(&format!(r"\b{}\b",regex::escape(&name.to_lowercase()))).is_match(&t)).max_by_key(|s|s.len()).map(|n|(*n).to_owned())
}
