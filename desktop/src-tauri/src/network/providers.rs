
use super::{*,security::*,stream_parser::Parser};
use base64::{Engine,engine::general_purpose::STANDARD as B64};
use tokio::time::{timeout,Duration};
pub fn payload(root:&Path,p:&V,g:&V,assembly:&V)->Result<(String,V)>{
 let provider=s(&p["providerType"]);let base=endpoint(p);let model=s(&p["modelId"]);let stream=b(&g["stream"]);let max=num(&g["maxResponseTokens"],1024).clamp(1,1000000);
 let thinking=b(&g["enableThinking"]);let raw_budget=num(&g["thinkingBudgetTokens"],2048);let budget=if provider=="CLAUDE"{raw_budget.clamp(1024,1000000)}else{raw_budget.clamp(0,1000000)};
 let mut params=sampler_filter::params(p,g);let raw=&assembly["rawTextPrompt"];let mut messages=vec![];let mut system=vec![];
 for m in list(&assembly["messages"]){let mut role=s(&m["role"]).to_lowercase();let text=s(&m["content"]);
 if matches!(provider,"CLAUDE"|"GEMINI")&&role=="system"{system.push(text);continue}
 if provider=="GEMINI"&&role=="assistant"{role="model".into()}
 let mut parts=vec![];let mut images=vec![];
 if !text.is_empty(){parts.push(if provider=="GEMINI"{json!({"text":text})}else{json!({"type":"text","text":text})})}
 for path in list(&m["imagePaths"]){let bytes=db::media::read_owned(root,s(path))?;if provider=="CLAUDE"{ensure!(bytes.len()<=3600000,"Claude 单张图片超限")}
 let mime=image::guess_format(&bytes)?.to_mime_type();let data=B64.encode(bytes);
 match provider{"OLLAMA"=>images.push(data),"GEMINI"=>parts.push(json!({"inlineData":{"mimeType":mime,"data":data}})),"CLAUDE"=>parts.push(json!({"type":"image","source":{"type":"base64","media_type":mime,"data":data}})),_=>parts.push(json!({"type":"image_url","image_url":{"url":format!("data:{mime};base64,{data}")}}))}}
 if provider=="GEMINI"&&parts.is_empty(){parts.push(json!({"text":""}));}
 messages.push(match provider{
  "GEMINI"=>json!({"role":role,"parts":parts}),
  "OLLAMA"=>if images.is_empty(){json!({"role":role,"content":text})}else{json!({"role":role,"content":text,"images":images})},
  _ if parts.len()>1||!list(&m["imagePaths"]).is_empty()=>json!({"role":role,"content":parts}),
  _=>json!({"role":role,"content":text})
 })
 }
 let system=system.join("\n\n");let text_mode=raw.is_string();let (url,mut body)=match provider{
 "CLAUDE"=>{
  let claude_msgs=if text_mode{json!([{"role":"user","content":raw}])}else{json!(messages)};
  merge(&mut params,&json!({"model":model,"messages":claude_msgs,"max_tokens":if thinking{budget+max.max(256)}else{max},"stream":stream}));
  if !text_mode&&!system.is_empty(){params["system"]=json!(system)}
  if thinking{params["thinking"]=json!({"type":"enabled","budget_tokens":budget});for k in ["temperature","top_p","top_k"]{params.as_object_mut().unwrap().remove(k);}}
  (join(base,"/v1/messages"),params)
 },
 "GEMINI"=>{
  params["maxOutputTokens"]=json!(max);if thinking{params["thinkingConfig"]=json!({"includeThoughts":true,"thinkingBudget":budget})}
  let contents=if text_mode{json!([{"role":"user","parts":[{"text":raw}]}])}else{json!(messages)};
  let mut v=json!({"contents":contents,"generationConfig":params});if !text_mode&&!system.is_empty(){v["systemInstruction"]=json!({"parts":[{"text":system}]})}
  if b(&p["geminiSafetyOff"]){v["safetySettings"]=json!(["HARASSMENT","HATE_SPEECH","SEXUALLY_EXPLICIT","DANGEROUS_CONTENT"].map(|k|json!({"category":format!("HARM_CATEGORY_{k}"),"threshold":"BLOCK_NONE"})))}
  (format!("{}/v1beta/models/{}:{}",base.trim_end_matches("/v1beta"),model.trim_start_matches("models/"),if stream{"streamGenerateContent?alt=sse"}else{"generateContent"}),v)
 },
 "OLLAMA"=>{
  params["num_predict"]=json!(max);params["num_ctx"]=g["maxContextTokens"].clone();
  let mut v=json!({"model":model,"options":params,"stream":stream});
  if thinking{v["think"]=json!(true);}
  if text_mode{v["prompt"]=raw.clone();v["raw"]=json!(true);}else{v["messages"]=json!(messages);}
  (format!("{}/api/{}",base.trim_end_matches("/api"),if text_mode{"generate"}else{"chat"}),v)
 },
 "KOBOLD_CPP"=>{merge(&mut params,&json!({"prompt":raw,"max_length":max,"max_context_length":g["maxContextTokens"]}));(format!("{base}{}",if stream{"/api/extra/generate/stream"}else{"/api/v1/generate"}),params)},
 "TEXT_GEN_WEBUI"=>{
  merge(&mut params,&json!({"model":model,"max_tokens":max,"stream":stream}));
  params[if text_mode{"prompt"}else{"messages"}]=if text_mode{raw.clone()}else{json!(messages)};
  (join(base,if text_mode{"/v1/completions"}else{"/v1/chat/completions"}),params)
 },
 _=>{
  merge(&mut params,&json!({"model":model,"max_tokens":max,"stream":stream}));
  params[if text_mode{"prompt"}else{"messages"}]=if text_mode{raw.clone()}else{json!(messages)};
  (format!("{base}{}",if text_mode{"/completions"}else{"/chat/completions"}),params)
 }
 };
 if !s(&p["extraBodyJson"]).trim().is_empty(){let extra:V=serde_json::from_str(s(&p["extraBodyJson"]))?;ensure!(extra.is_object());merge(&mut body,&extra)}
 Ok((url,body))
}
pub async fn complete(root:&Path,p:&V,g:&V,a:&V,mut progress:impl FnMut(&Parser))->Result<V>{
 let(url,mut body)=payload(root,p,g,a)?;let mut disabled:Vec<String>=vec![];
 let secs=|key:&str|Duration::from_secs(num(&p[key],90).clamp(1,1800)as u64);
 let start=tokio::time::Instant::now();let deadline=start+secs("firstTokenTimeoutSec");
 let mut resp=loop{let r=tokio::time::timeout_at(deadline,request(p,&url,true)?.json(&body).send()).await??;
 if r.status().is_success(){break r}
 let status=r.status().as_u16();
 let mut r=r;let mut buf=vec![];while let Some(c)=r.chunk().await.ok().flatten(){if buf.len()+c.len()>131072{break}buf.extend(c)}
 let err_body=String::from_utf8_lossy(&buf).into_owned();
 if (status==400||status==422)&&disabled.len()<19{
  if let Some(name)=sampler_filter::refused(&err_body){
   let mut removed=false;for k in ["","options","generationConfig"]{let v=if k.is_empty(){&mut body}else{&mut body[k]};if v.as_object_mut().and_then(|o|o.remove(&name)).is_some(){removed=true}}
   if removed{disabled.push(name);continue}
  }
 }
 let clean=engine::re(r"(?i)(bearer\s+|sk-|ant-|AIza)[A-Za-z0-9._-]{6,}").replace_all(err_body.trim(),"[已脱敏]");
 let snippet:String=clean.chars().take(180).collect();
 if snippet.is_empty(){bail!("HTTP {status}")}else{bail!("HTTP {status} {snippet}")}
 };
 let mut parser=Parser::default();let mut pending=Vec::new();let mut size=0;let mut reasoning_ms=None;
 let streaming=b(&g["stream"]);
 loop{let wait=if parser.text.is_empty()&&parser.reasoning.is_empty(){deadline.saturating_duration_since(tokio::time::Instant::now())}else{secs("streamIdleTimeoutSec")};
 let Some(chunk)=timeout(wait,resp.chunk()).await??else{break};size+=chunk.len();ensure!(size<=32*1024*1024);pending.extend_from_slice(&chunk);
 if streaming{let mut pos=0;for(i,c)in pending.iter().enumerate(){if *c==b'\n'{parser.line(&pending[pos..i])?;pos=i+1}}pending.drain(..pos);
 if !parser.reasoning.is_empty()&&parser.text.is_empty(){reasoning_ms=Some(start.elapsed().as_millis())}progress(&parser)}
 }
 if streaming{if !pending.is_empty(){parser.line(&pending)?;}parser.finish()?;}else{parser.event(&serde_json::from_slice(&pending)?)?;parser.finish()?;}
 ensure!(!parser.text.is_empty()||!parser.reasoning.is_empty(),"空响应");progress(&parser);
 Ok(json!({"text":parser.text,"reasoning":parser.reasoning,"duration":start.elapsed().as_millis(),"reasoningMs":reasoning_ms,"disabled":disabled}))
}
pub async fn models(p:&V)->Result<V>{
 let base=endpoint(p);let url=match s(&p["providerType"]){"GEMINI"=>format!("{}/v1beta/models",base.trim_end_matches("/v1beta")),"OLLAMA"=>format!("{}/api/tags",base.trim_end_matches("/api")),"KOBOLD_CPP"=>format!("{base}/api/v1/model"),"CLAUDE"|"TEXT_GEN_WEBUI"=>join(base,"/v1/models"),_=>format!("{base}/models")};
 let start=now();let v=json_req(request(p,&url,false)?).await?;let mut ids=vec![];
 if v["result"].is_string(){ids.push(s(&v["result"]))}
 for x in list(&v["data"]).iter().chain(list(&v["models"])){ids.push(x["id"].as_str().unwrap_or(s(&x["name"])).trim_start_matches("models/"))}
 Ok(json!({"models":ids,"latency":now()-start}))
}
