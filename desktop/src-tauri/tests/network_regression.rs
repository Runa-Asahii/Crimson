use bar_route::{*,network::*};
use serde_json::{json,Value as V};use anyhow::Result;

use axum::{Json,Router,extract::OriginalUri,response::IntoResponse,routing::post};
async fn reply(OriginalUri(uri):OriginalUri,Json(body):Json<V>)->axum::response::Response{
 let path=uri.path();let output=match path{
 "/v1/messages"=>{assert_eq!(body["max_tokens"],2304);"data: {\"delta\":{\"thinking\":\"r\"}}\ndata: {\"delta\":{\"text\":\"hello\"}}\n"},
 "/api/chat"=>"{\"message\":{\"content\":\"hello\"}}\n",
 "/api/extra/generate/stream"=>"data: {\"token\":\"hello\"}\n",
 "/v1/images/generations"=>return Json(json!({"data":[{"b64_json":"YWJj"}]})).into_response(),
 "/sdapi/v1/txt2img"=>return Json(json!({"images":["YWJj"]})).into_response(),
 "/prompt"=>return Json(json!({"prompt_id":"q"})).into_response(),
 _ if path.ends_with(":generateContent")=>return Json(json!({"candidates":[{"content":{"parts":[{"inlineData":{"data":"YWJj"}}]}}]})).into_response(),
 _ if path.ends_with(":streamGenerateContent")=>{assert_eq!(body["safetySettings"][0]["threshold"],"BLOCK_NONE");"data: {\"candidates\":[{\"content\":{\"parts\":[]}}]}\ndata: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"hello\"}]}}]}\n"},
 _=>": heartbeat\ndata: {\"choices\":[{\"delta\":{\"content\":\"<think>r</think>hello\"}}]}\ndata: [DONE]\n"
 };output.into_response()
}
async fn server()->Result<String>{
 let router=Router::new().route("/history/q",axum::routing::get(||async{Json(json!({"q":{"outputs":{"x":{"images":[{"filename":"a"}]}}}}))})).route("/view",axum::routing::get(||async{"abc"})).fallback(post(reply));
 let listener=tokio::net::TcpListener::bind("127.0.0.1:0").await?;let url=format!("http://{}",listener.local_addr()?);
 tokio::spawn(async move{axum::serve(listener,router).await.unwrap()});Ok(url)
}
#[tokio::test]async fn six_providers_streaming()->Result<()>{
 let base=server().await?;let g=engine::fill("GenerationSettings",json!({"enableThinking":true,"maxResponseTokens":64}));let tmp=tempfile::tempdir()?;
 for name in ["OPENAI_COMPAT","CLAUDE","GEMINI","OLLAMA","KOBOLD_CPP","TEXT_GEN_WEBUI"]{
 let p=json!({"providerType":name,"modelId":"demo","baseUrl":base,"geminiSafetyOff":true});let a=json!({"messages":[{"role":"USER","content":"question"}],"rawTextPrompt":if name=="KOBOLD_CPP"{json!("question")}else{V::Null}});
 let r=providers::complete(tmp.path(),&p,&g,&a,|_|{}).await?;assert_eq!(r["text"],"hello","{name}");if name=="CLAUDE"{assert_eq!(r["reasoning"],"r")}}
 Ok(())
}
#[tokio::test]async fn four_image_protocols()->Result<()>{
 let url=server().await?;let req=json!({"prompt":"x\"\\\n{{seed}}","width":512,"height":512,"seed":42,"negative":"n"});
 let x=image_gen::workflow(&json!({"modelId":"a"}),&req)?;assert_eq!(x["6"]["inputs"]["text"],req["prompt"]);
 for kind in ["SD_WEBUI","OPENAI_IMAGES","GEMINI","COMFY_UI"]{let p=json!({"type":kind,"providerType":kind,"modelId":"gpt-image-1","baseUrl":url});assert_eq!(image_gen::generate(&p,&req).await?,b"abc")}Ok(())
}
#[test]fn parser_and_network_policy()->Result<()>{
 let mut p=stream_parser::Parser::default();p.feed("</think>hi<thi","",false);p.feed("nk>ab</think>end","",true);assert_eq!(p.text,"hiend");assert_eq!(p.reasoning,"ab");
 assert!(security::check("http://example.org",false).is_err());for addr in ["localhost","10.1.0.1","192.168.1.1","100.72.0.1","printer.local","[::1]"]{assert!(security::check(&format!("http://{addr}"),false).is_ok())}
 assert_eq!(sampler_filter::refused("unknown parameter: top_p"),Some("top_p".into()));assert_eq!(sampler_filter::FIELDS.len(),19);
 let g=engine::fill("GenerationSettings",json!({"topK":0,"minP":0.0}));
 let (_,body)=providers::payload(std::path::Path::new("."),&json!({"providerType":"CLAUDE","modelId":"c","baseUrl":"https://api.anthropic.com"}),&g,&json!({"messages":[{"role":"USER","content":"hi"}]}))?;
 assert!(body.get("top_k").is_none());
 let (u,_)=providers::payload(std::path::Path::new("."),&json!({"providerType":"OPENAI_COMPAT","modelId":"m","baseUrl":"https://ark.cn-beijing.volces.com/api/v3"}),&g,&json!({"messages":[{"role":"USER","content":"hi"}]}))?;
 assert_eq!(u,"https://ark.cn-beijing.volces.com/api/v3/chat/completions");
 // P2-R2-5: invalid UTF-8 in SSE comment line does not abort parsing
 let mut sp=stream_parser::Parser::default();
 sp.line(b": bad \xff utf8")?;
 sp.line(br#"data: {"choices":[{"delta":{"content":"ok"}}]}"#)?;
 sp.finish()?;
 assert_eq!(sp.text,"ok");
 Ok(())
}
#[test]fn extension_safety_and_rollback()->Result<()>{
 let tmp=tempfile::tempdir()?;let store=db::Store::new(tmp.path().into())?;
 assert!(extension_installer::remove(&store,"..").is_err());assert!(extension_installer::remove(&store,"").is_err());
 let zip=db::backup::archive([("test/manifest.json".into(),br#"{"js":"index.js"}"#.to_vec()),("test/index.js".into(),b"test".to_vec())].into())?;
 extension_installer::install(&store,&zip,"","","")?;
 let bad=db::backup::archive([("test/manifest.json".into(),br#"{"js":"../escape"}"#.to_vec())].into())?;
 assert!(extension_installer::install(&store,&bad,"","","").is_err());
 assert!(store.root.join("extensions/test/index.js").exists());extension_installer::remove(&store,"test")?;assert!(store.root.join("extensions").exists());Ok(())
}
