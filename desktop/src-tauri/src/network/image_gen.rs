
use super::{*,security::*};
use base64::{Engine,engine::general_purpose::STANDARD};
pub fn can_reuse_chat_profile(p:&V)->bool{
 if !p.is_object(){return false}
 if p["providerType"]=="GEMINI"{return true}
 if p["providerType"]!="OPENAI_COMPAT"{return false}
 let Ok(u)=url::Url::parse(endpoint(p)) else {return false};
 let Some(h)=u.host_str().map(|x|x.to_ascii_lowercase()) else {return false};
 ["api.siliconflow.cn","api.siliconflow.com","api.openai.com","api.x.ai","api.together.xyz","api.together.ai","api.fireworks.ai","api.novita.ai"].iter().any(|d|h==*d||h.ends_with(&format!(".{d}")))
}
pub fn reused_model_hint(p:&V)->&'static str{
 if p["providerType"]=="GEMINI"{return "gemini-2.0-flash-exp-image-generation"}
 let h=url::Url::parse(endpoint(p)).ok().and_then(|u|u.host_str().map(|x|x.to_ascii_lowercase())).unwrap_or_default();
 if h.contains("siliconflow")||h.contains("together"){"black-forest-labs/FLUX.1-schnell"}
 else if h=="api.x.ai"{"grok-2-image"}
 else{"gpt-image-1"}
}
pub fn workflow(p:&V,v:&V)->Result<V>{
 let raw=s(&p["comfyWorkflowJson"]);let template=if raw.trim().is_empty(){include_str!("comfy.txt")}else{raw};
 let ckpt=if s(&p["modelId"]).trim().is_empty(){"v1-5-pruned-emaonly.safetensors"}else{s(&p["modelId"]).trim()};
 let text=engine::re(r"\{\{(width|height|prompt|negative|seed|checkpoint)\}\}").replace_all(template,|c:&regex::Captures|{
 let k=&c[1];match k{
  "prompt"|"negative"=>{let x=json!(s(&v[k])).to_string();x[1..x.len()-1].to_string()},
  "checkpoint"=>{let x=json!(ckpt).to_string();if raw.trim().is_empty(){x}else{x[1..x.len()-1].to_string()}},
  _=>v[k].to_string()
 }});
 Ok(serde_json::from_str(&text)?)
}
pub async fn generate(p:&V,v:&V)->Result<Vec<u8>>{
 let mut v=v.clone();let w=num(&v["width"],1024).clamp(128,2048);let h=num(&v["height"],1024).clamp(128,2048);let seed=num(&v["seed"],rand::random::<u32>()as i64);
 let negative=v.get("negative").and_then(V::as_str).unwrap_or(s(&p["negativePrompt"])).to_owned();merge(&mut v,&json!({"width":w,"height":h,"seed":seed,"negative":negative}));
 let text=s(&v["prompt"]);ensure!(!text.is_empty());let base=endpoint(p);let model=s(&p["modelId"]).trim();
 let post=|path:&str|request(p,&join(base,path),true);
 let bytes=match s(&p["type"]){
 "PUBLIC_FLUX"=>{let path=percent_encoding::utf8_percent_encode(text,percent_encoding::NON_ALPHANUMERIC);return public_image(&format!("https://image.pollinations.ai/prompt/{path}?width={w}&height={h}&model=flux&seed={seed}&nologo=true")).await},
 "SD_WEBUI"=>{
  let mut payload=json!({"prompt":text,"negative_prompt":v["negative"],"width":w,"height":h,"seed":seed,"steps":p["steps"],"cfg_scale":p["cfgScale"]});
  if !model.is_empty(){payload["override_settings"]=json!({"sd_model_checkpoint":model});}
  let data=json_req(post("/sdapi/v1/txt2img")?.json(&payload)).await?;s(&data["images"][0]).to_string()
 },
 "COMFY_UI"=>{let result=json_req(post("/prompt")?.json(&json!({"prompt":workflow(p,&v)?}))).await?;
 let id=s(&result["prompt_id"]);db::media::safe_entry(id)?;
 for _ in 0..90{tokio::time::sleep(std::time::Duration::from_millis(1000)).await;
 let hist=json_req(request(p,&format!("{base}/history/{id}"),false)?).await?;
 if hist[id]["status"]["status_str"]=="error"{bail!("ComfyUI 生成失败")}
 if let Some(pic)=hist[id]["outputs"].as_object().and_then(|m|m.values().find_map(|x|list(&x["images"]).first())){
 let r=request(p,&format!("{base}/view"),false)?.query(&[("filename",s(&pic["filename"])),("subfolder",s(&pic["subfolder"])),("type",s(&pic["type"]))]);
 return read(r.send().await?,32*1024*1024).await}}
 bail!("生图超时")},
 _ if p["providerType"]=="GEMINI"=>{let gmodel=if model.is_empty(){"gemini-2.0-flash-exp-image-generation"}else{model};let url=format!("{}/v1beta/models/{}:generateContent",base.trim_end_matches("/v1beta"),gmodel);
 let data=json_req(request(p,&url,true)?.json(&json!({"contents":[{"parts":[{"text":text}]}],"generationConfig":{"responseModalities":["TEXT","IMAGE"]}}))).await?;
 list(&data["candidates"][0]["content"]["parts"]).iter().find_map(|x|x["inlineData"]["data"].as_str()).context("未获得图片")?.to_owned()},
 _=>{
  let m=if model.is_empty(){"gpt-image-1"}else{model};
  let is_sf=base.to_ascii_lowercase().contains("siliconflow");
  let size=if m.starts_with("gpt-image-1"){if h>w{"1024x1536".into()}else if w>h{"1536x1024".into()}else{"1024x1024".into()}}
   else if m.starts_with("dall-e-3"){if h>w{"1024x1792".into()}else if w>h{"1792x1024".into()}else{"1024x1024".into()}}
   else{format!("{w}x{h}")};
  let mut args=if is_sf{json!({"model":m,"prompt":text,"image_size":size,"batch_size":1})}else{json!({"model":m,"prompt":text,"size":size,"n":1})};
  if m.starts_with("dall-e"){args["response_format"]=json!("b64_json")}
  let data=json_req(post("/v1/images/generations")?.json(&args)).await?;
  let x=if data["images"][0].is_object(){&data["images"][0]}else{&data["data"][0]};
  if let Some(url)=x["url"].as_str(){
   let same_lan_origin=(||->Option<bool>{
    let base_u=url::Url::parse(base).ok()?;
    let img_u=url::Url::parse(url).ok()?;
    let bh=base_u.host_str()?;let ih=img_u.host_str()?;
    Some(private(bh)&&private(ih)&&bh.eq_ignore_ascii_case(ih)&&base_u.port_or_known_default()==img_u.port_or_known_default()&&base_u.scheme()==img_u.scheme())
   })().unwrap_or(false);
   return if same_lan_origin{read(request(p,url,false)?.send().await?,32*1024*1024).await}else{public_image(url).await};
  }
  s(&x["b64_json"]).to_owned()
 }
 };
 ensure!(!bytes.is_empty(),"未获得图片");Ok(STANDARD.decode(bytes.split(',').next_back().unwrap_or(""))?)
}
