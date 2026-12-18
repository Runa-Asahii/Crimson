use bar_route::{*,engine::*};
use serde_json::{json,Value as V};use anyhow::Result;

#[test]fn precision_and_read_only_history(){
 let mut m=macro_engine::Macros::default();
 assert_eq!(m.expand("{{setvar::x::0.1}}{{addvar::x::0.2}}{{getvar::x}}",true),"0.3");
 m.expand("{{setvar::x::old}}{{decvar::x}}",false);assert_eq!(m.vars["x"],"0.3");
 assert!((6..=25).contains(&macro_engine::roll("d20+5").unwrap()));
 assert_eq!(macro_engine::roll("2d1+2147483648"),Some(2147483650));
 assert_eq!(macro_engine::DisplayMacroExpander::preview("<script>hidden</script><b>text</b><options>a</options>"),"text")
}
#[test]fn js_regex_flags_lookaround_captures()->Result<()>{
 let mut m=macro_engine::Macros::default();m.names.insert("char".into(),"a.b".into());
 let script=json!({"findRegex":r"/(?<=:)(\w+)(?=!)/gimsuydv","replaceString":"$1-$$-$&-{{match}}","trimStrings":["q"]});
 assert_eq!(regex_engine::apply(&script,":qA!",0,&mut m)?,":A-$-A-A!");
 assert_eq!(regex_engine::apply(&json!({"findRegex":"/{{char}}/g","replaceString":"found","substituteRegex":2}),"axb a.b",0,&mut m)?,"axb found");
 assert_eq!(regex_engine::apply(&json!({"findRegex":r"/(.)\1/g","replaceString":"$1","minDepth":2}),"aa",3,&mut m)?,"a");
 let v=regex_engine::split("go<options>1. left|2) right\n3、stay</options><draw>night</draw>");assert_eq!(v["options"],json!(["left","right","stay"]));assert_eq!(v["draws"][0],"night");Ok(())
}
#[test]fn lore_budget_recursion_and_state(){
 let mut book=json!({"id":"a","recursiveScanning":true,"tokenBudget":0,"entries":[{"uid":1,"keys":["雨"],"content":"second","matchWholeWords":true,"sticky":1,"cooldown":2},{"uid":2,"keys":["second"],"content":"done","order":220}]});
 let mut state=json!({});let out=lorebook_engine::scan(&book,&["下雨天".into()],1,&mut state);assert_eq!(out.len(),2);assert_eq!(out[0]["uid"],2);assert_eq!(state,json!({"a/1":1}));
 assert_eq!(lorebook_engine::scan(&book,&[],2,&mut state).len(),2);
 assert!(lorebook_engine::scan(&book,&["雨".into()],3,&mut state).is_empty());
 book["entries"][0]["constant"]=json!(true);book["tokenBudget"]=json!(2);assert_eq!(lorebook_engine::scan(&book,&["second".into()],10,&mut state)[0]["uid"],1)
}
#[test]fn prompt_depth_overrides_and_templates(){
 let messages=vec![json!({"role":"USER","content":"test","imagePaths":["1"]}),json!({"role":"USER","content":"two","imagePaths":["2"]})];
 for mode in ["MERGE_CONSECUTIVE","SEMI_STRICT","STRICT","SINGLE_USER"]{assert_eq!(prompt_pipeline::post(messages.clone(),mode)[0]["imagePaths"],json!(["1","2"]))}
 let mut signatures=std::collections::HashSet::new();for template in ["llama-3","gemma","mistral","alpaca","chatml","raw"]{let t=prompt_pipeline::render(&messages,template,"ready");assert!(t.ends_with("ready")&&signatures.insert(t))}
 let mut d=json!({"cards":[{"id":"c","name":"A","depthPrompt":"DEPTH"}],"presets":[db::seeds::preset(false)],"prefs":{"autoOptionsEnabled":true},"nodes":[{"id":"n","chatId":"h","role":"USER","content":"yes<options>secret</options>{{setvar::old::yes}}"}]});
 let mut c=json!({"id":"h","characterId":"c","activeLeafNodeId":"n","autoOptionsOverride":false,"authorNote":"NOTE","authorNoteFrequency":0});
 let a=prompt_pipeline::assemble(&d,&c,&V::Null);let text=a["messages"].to_string();
 assert!(!text.contains("NOTE")&&!text.contains("options")&&text.contains("DEPTH")&&text.contains("yes"));assert!(a["updatedVariables"]["old"].is_null());
 d["presets"][0]["blocks"]=json!([]);c["autoOptionsOverride"]=json!(true);
 let out=prompt_pipeline::assemble(&d,&c,&V::Null)["messages"].to_string();assert!(out.contains("DEPTH")&&out.contains("<options>"))
}
#[test]fn portable_card_png_charx_unknown_fields()->Result<()>{
 let tmp=tempfile::tempdir()?;let store=db::Store::new(tmp.path().into())?;
 let v=json!({"spec":"chara_card_v3","data":{"name":"Test","first_mes":"Hi","extensions":{"unknown":{"preserve":"yes"}}}});let id=card_codec::import(&store,v.to_string().as_bytes())?;
 let d=store.data();let c=find(&d,"cards",&id);assert_eq!(card_codec::encode(&d,c,1)["first_mes"],"Hi");
 let mut png=card_codec::export(&store,&d,c,"png")?;assert!(png.windows(6).any(|v|v==b"chara\0"));let parsed=card_codec::png(&png,None)?.0;
 assert_eq!(parsed["data"]["extensions"]["unknown"]["preserve"],"yes");png[23]^=1;assert!(card_codec::png(&png,None).is_err());
 let zip=card_codec::export(&store,&d,c,"charx")?;let id=card_codec::import(&store,&zip)?;assert!(find(&store.data(),"cards",&id)["avatarPath"].is_string());Ok(())
}
#[test]fn tolerant_st_and_swipes()->Result<()>{
 for (a,mode) in [("semi-tools","SEMI_STRICT"),("merge-tools","MERGE_CONSECUTIVE"),("strict-tools","STRICT")]{
 let p=st_codec::preset(&json!({"prompt_post_processing":a,"openai_max_tokens":4.0,"temperature":null,"prompts":[{"identifier":"main"},{"identifier":"other"}],"prompt_order":[{"order":[{"identifier":"main","enabled":true}]}]}));assert_eq!(p["generationSettings"]["postProcessing"],mode);assert_eq!(p["generationSettings"]["maxResponseTokens"],4);assert_eq!(p["blocks"][1]["enabled"],false)}
 let mut d=json!({"nodes":[],"chats":[]});
 let id=jsonl_tree_codec::import(&mut d,&json!({"id":"c"}),"{}\n{\"mes\":\"b\",\"swipes\":[\"a\",\"b\"],\"swipe_id\":1,\"swipe_info\":[{\"extra\":{\"reasoning\":\"A\"}},{\"extra\":{\"reasoning\":\"B\"}}]}")?;
 let text=jsonl_tree_codec::export(&d,find(&d,"chats",&id));let row:V=serde_json::from_str(text.lines().nth(1).unwrap())?;
 assert_eq!(row["swipe_info"][0]["extra"]["reasoning"],"A");assert_eq!(row["swipe_info"][1]["extra"]["reasoning"],"B");Ok(())
}
#[test]fn html_slash_mvu_and_recall(){
 let parts=frontend_extractor::extract("abc \x60<div>code</div>\x60\n<style>b{}</style><div title=\"a>b\">hello</div>");assert_eq!(parts.len(),2);assert!(s(&parts[1]["html"]).starts_with("<style>"));
 assert_eq!(frontend_extractor::extract("<script>test()</script>")[0]["isInvisibleScriptOnly"],true);
 let mut m=macro_engine::Macros::default();let out=slash_command::run(r"/pass don't\|stop | /send | /trigger",&mut m);assert_eq!(out["send"][0]["content"],"don't|stop");assert_eq!(list(&out["send"]).len(),1);assert!(b(&out["trigger"]));
 assert_eq!(slash_command::run("/pass a || /echo",&mut m)["result"],"");
 let mut vars=json!({"o":{"a":1}});slash_command::VariableStoreHelper::update(&mut vars,&json!({"o":{"b":2}}),false);assert_eq!(vars["o"],json!({"a":1,"b":2}));
 assert_eq!(vector_memory::recall("雨伞",&["夜晚".into(),"深蓝雨伞".into()],1,0.1),vec!["深蓝雨伞"]);
 assert_eq!(copilot::repair("<think>{}</think> text {\"a\":\"}\",}").unwrap()["a"],"}")
}
#[test]fn pinned_memories_and_slash_compat(){
 let d=json!({"cards":[{"id":"c","name":"A"}],"presets":[db::seeds::preset(false)],"prefs":{"vectorConfig":{"enabled":false}},"nodes":[{"id":"n","chatId":"h","role":"USER","content":"hi"}],"memories":[{"id":"m1","chatId":"h","text":"PINNED_FACT"}]});
 let c=json!({"id":"h","characterId":"c","activeLeafNodeId":"n"});
 let out=prompt_pipeline::assemble(&d,&c,&V::Null)["messages"].to_string();
 assert!(out.contains("PINNED_FACT"));
 let mut m=macro_engine::Macros::default();
 assert_eq!(macro_engine::Macros::default().expand("{{random::a::b}}",false),"{{random::a::b}}");
 assert_eq!(slash_command::run("/SETVAR k v | /GETVAR k",&mut m)["result"],"v");
 assert_eq!(slash_command::run("/delvar k | /getvar k",&mut m)["result"],"");
 assert_eq!(slash_command::run("/hide 2",&mut m)["actions"],json!([{"command":"hide","index":2,"hidden":true}]));
 // P1-R2-1 & P3-R2-3: $0 / out-of-bounds $N preserved verbatim & [^]] not corrupted
 assert_eq!(regex_engine::apply(&json!({"findRegex":"/foo/g","replaceString":"$0|$1|$10|$$|$&"}),"foo",0,&mut m).unwrap(),"$0|$1|$10|$|foo");
 assert!(regex_engine::compile("/[^]]+/g",false).unwrap().0.is_match("abc").unwrap());
 // P1-1 & P1-2: lorebook scanDepth not shifted by card description/personality/scenario, and Summarize(pos=0) stays before chat history
 let d2=json!({
  "cards":[{"id":"c","name":"A","description":"desc","personality":"pers","scenario":"scen"}],
  "presets":[{"id":"pr","name":"P","isDefault":true,"blocks":[{"identifier":"main","name":"M","role":"SYSTEM","content":"SYS","enabled":true,"marker":"MAIN"},{"identifier":"wib","name":"W","role":"SYSTEM","content":"","enabled":true,"marker":"WORLD_INFO_BEFORE"},{"identifier":"hist","name":"H","role":"SYSTEM","content":"","enabled":true,"marker":"CHAT_HISTORY"}],"generationSettings":models::GenerationSettings::default()}],
  "books":[{"id":"b","name":"B","isGlobal":true,"scanDepth":2,"entries":[{"uid":1,"keys":["target_kw"],"content":"LORE_HIT","enabled":true,"position":"BEFORE_CHAR"}]}],
  "prefs":{"summarizeConfig":{"enabled":true,"position":0,"depth":1,"role":"SYSTEM","injectionTemplate":"SUM:{{summary}}"}},
  "nodes":[{"id":"n1","chatId":"h","parentId":null,"role":"USER","content":"target_kw"},{"id":"n2","chatId":"h","parentId":"n1","role":"ASSISTANT","content":"reply"}]
 });
 let c2=json!({"id":"h","characterId":"c","activeLeafNodeId":"n2","summaryText":"SUMMARY_BODY"});
 let a2=prompt_pipeline::assemble(&d2,&c2,&V::Null);
 let msgs=list(&a2["messages"]);
 assert!(msgs.iter().any(|x|s(&x["content"]).contains("LORE_HIT")));
 let sum_idx=msgs.iter().position(|x|s(&x["content"]).contains("SUMMARY_BODY")).unwrap();
 let hist_idx=msgs.iter().position(|x|s(&x["content"]).contains("target_kw")).unwrap();
 assert!(sum_idx<hist_idx);
 // P1-R2-3: ST lorebook export keeps integer position/role/selectiveLogic inside extensions
 let st_book=st_codec::lore(&json!({"name":"B","entries":[{"uid":1,"key":["k"],"content":"c","extensions":{"position":4,"role":1,"selectiveLogic":3}}]}));
 let exported=st_codec::export("books",&st_book);
 assert!(exported["entries"][0]["extensions"]["position"].is_number());
 assert!(exported["entries"][0]["extensions"]["role"].is_number());
 assert!(exported["entries"][0]["extensions"]["selectiveLogic"].is_number());
 // P1-R2-4: JSONL export includes ST metadata header even when rawMetadata is empty
 let jsonl=jsonl_tree_codec::export(&d2,&json!({"id":"h","characterId":"c","activeLeafNodeId":"n2","rawMetadata":""}));
 let hdr:V=serde_json::from_str(jsonl.lines().next().unwrap()).unwrap();
 assert_eq!(hdr["character_name"],"A");
 assert!(hdr["chat_metadata"].is_object());
}
