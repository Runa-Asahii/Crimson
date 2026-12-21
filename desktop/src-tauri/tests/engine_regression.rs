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
#[test]fn redteam_deepest_dive_regressions()->Result<()>{
 // BF1-P1-01 & BF1-P2-02: snake_case sync on export + useProbability:false
 let mut book=st_codec::lore(&json!({"name":"B","scan_depth":2,"token_budget":512,"recursive_scanning":false,"max_recursion_steps":1,"entries":[{"uid":1,"key":["kw"],"content":"ok","useProbability":false,"probability":0}]}));
 assert_eq!(book["entries"][0]["probability"],100);
 book["scanDepth"]=json!(10);book["tokenBudget"]=json!(4096);book["recursiveScanning"]=json!(true);book["maxRecursionSteps"]=json!(5);
 let exp=st_codec::export("books",&book);
 assert_eq!(exp["scan_depth"],10);assert_eq!(exp["token_budget"],4096);assert_eq!(exp["recursive_scanning"],true);assert_eq!(exp["max_recursion_steps"],5);
 // BF1-P1-02: embeded:/// triple slash import + BF1-P2-03 greetingTitles sanitization
 let tmp=tempfile::tempdir()?;let store=db::Store::new(tmp.path().into())?;
 let mut zfiles=std::collections::BTreeMap::new();
 zfiles.insert("card.json".into(),json!({"spec":"chara_card_v3","data":{"name":"CharX","extensions":{"bar_route":{"greetingTitles":{"0":"开场","bad":123}}},"assets":[{"type":"icon","name":"main","ext":"png","uri":"embeded:///assets/icon/main.png"}]}}).to_string().into_bytes());
 zfiles.insert("assets/icon/main.png".into(),vec![137,80,78,71,13,10,26,10]);
 let cid=card_codec::import(&store,&db::backup::archive(zfiles)?)?;
 let card_row=find(&store.data(),"cards",&cid).clone();
 assert!(card_row["avatarPath"].as_str().is_some_and(|x|!x.is_empty()));
 assert_eq!(card_row["greetingTitles"],json!({"0":"开场"}));
 // BF1-P1-03, BF1-P1-04, BF4-P2-01, BF4-P2-02, BF4-P2-03
 let d=json!({
  "cards":[{"id":"c","name":"凌夜","linkedLorebookIds":["b1"]}],
  "personas":[{"id":"pe","name":"玩家","isDefault":true}],
  "presets":[{"id":"pr","name":"P","isDefault":true,"blocks":[{"identifier":"main","name":"M","role":"SYSTEM","content":"{{setvar::tone::dark}}SYS","enabled":true,"marker":"MAIN"},{"identifier":"wia","name":"W","role":"SYSTEM","content":"","enabled":true,"marker":"WORLD_INFO_AFTER"},{"identifier":"hist","name":"H","role":"SYSTEM","content":"","enabled":true,"marker":"CHAT_HISTORY"}],"generationSettings":{"postProcessing":"STRICT","assistantPrefill":"<think>","maxContextTokens":8192,"maxResponseTokens":1024}}],
  "books":[{"id":"b1","name":"B1","scanDepth":2,"entries":[{"uid":1,"keys":["凌夜"],"content":"TONE={{getvar::tone}}","enabled":true,"position":"AFTER_CHAR"}]}],
  "scripts":[{"id":"s1","findRegex":"/(.+)/g","replaceString":"[U:$1]","placement":["USER_INPUT"],"promptOnly":true,"enabled":true}],
  "memories":[{"id":"m1","chatId":"h","text":"深海恐惧"}],
  "prefs":{"vectorConfig":{"enabled":true,"topK":3,"minScore":0.05,"protectRecentMessages":1,"queryMessages":2,"role":"SYSTEM","depth":1,"injectionTemplate":"RAG:{{text}}"}},
  "nodes":[{"id":"n1","chatId":"h","parentId":null,"role":"SYSTEM","content":"SYS_NOTE"},{"id":"n2","chatId":"h","parentId":"n1","role":"ASSISTANT","content":"{{char}}推开了门，深海恐惧。"}]
 });
 let a=prompt_pipeline::assemble(&d,&json!({"id":"h","characterId":"c","activeLeafNodeId":"n2"}),&V::Null);
 let msgs=list(&a["messages"]);
 let full=a["messages"].to_string();
 assert!(full.contains("TONE=dark"),"MAIN setvar must precede WORLD_INFO getvar: {full}");
 assert!(!full.contains("[U:SYS_NOTE]"),"SYSTEM history must skip USER_INPUT regex: {full}");
 assert_eq!(full.matches("深海恐惧").count(),2,"pinned memory must not be duplicated by RAG (1 pinned + 1 history): {full}");
 let roles:Vec<&str>=msgs.iter().map(|m|s(&m["role"])).collect();
 for w in roles.windows(2){assert!(!(w[0]=="ASSISTANT"&&w[1]=="ASSISTANT"),"consecutive ASSISTANT must not occur: {roles:?}");}
 // BF1-P2-01 & BF4-P2-04: named captures, $`, $'
 let mut m=macro_engine::Macros::default();
 assert_eq!(regex_engine::apply(&json!({"findRegex":"/(?<hp>\\d+)\\/\\d+/g","replaceString":"HP:$<hp> [$`|$']"}),"a 42/100 b",0,&mut m)?,"a HP:42 [a | b] b");
 // BF1-P3-01: roll invalid preserved, random empty skipped
 assert_eq!(m.expand("{{roll:bad}}",true),"{{roll:bad}}");
 assert_eq!(m.expand("{{random::::only::}}",true),"only");
 // BF4-P2-07: extension_manifest js:"" & backslash & name/homepage
 let ext=extension_manifest::parse(&json!({"name":"ExtName","js":"","css":"dist\\app.css","homepage":"https://example.com"}),"myext","https://github.com/a/b","main")?;
 assert_eq!(ext["jsEntry"],"index.js");assert_eq!(ext["cssEntry"],"dist/app.css");assert_eq!(ext["displayName"],"ExtName");assert_eq!(ext["homePage"],"https://example.com");
 // BF4-P2-05: Ollama omits think when false, Gemini allows budget 0
 let (_,ollama_body)=network::providers::payload(tmp.path(),&json!({"providerType":"OLLAMA","baseUrl":"http://127.0.0.1:11434/api","modelId":"qwen"}),&json!({"enableThinking":false,"stream":false,"maxResponseTokens":64}),&json!({"messages":[{"role":"USER","content":"hi"}]}))?;
 assert!(ollama_body.get("think").is_none());
 let (_,gemini_body)=network::providers::payload(tmp.path(),&json!({"providerType":"GEMINI","baseUrl":"https://generativelanguage.googleapis.com","modelId":"gemini-2.5-flash"}),&json!({"enableThinking":true,"thinkingBudgetTokens":0,"stream":false,"maxResponseTokens":64}),&json!({"messages":[{"role":"USER","content":"hi"}]}))?;
 assert_eq!(gemini_body["generationConfig"]["thinkingConfig"]["thinkingBudget"],0);
 // BF2-P2-01: 7-day expired card cleanup keeps shared/global lorebook
 let tmp2=tempfile::tempdir()?;
 {
  let s2=db::Store::new(tmp2.path().into())?;
  s2.edit(|d|{
   db::put(d,"books",json!({"id":"b_shared","name":"S","isGlobal":true}))?;
   db::put(d,"books",json!({"id":"b_linked","name":"L","isGlobal":false}))?;
   db::put(d,"cards",json!({"id":"c_exp1","name":"E1","embeddedLorebookId":"b_shared","deletedAt":now()-8*86_400_000}))?;
   db::put(d,"cards",json!({"id":"c_exp2","name":"E2","embeddedLorebookId":"b_linked","deletedAt":now()-8*86_400_000}))?;
   db::put(d,"cards",json!({"id":"c_keep","name":"K","linkedLorebookIds":["b_linked"]}))?;
   Ok(())
  })?;
 }
 let s2_reopen=db::Store::new(tmp2.path().into())?;
 let d_now=s2_reopen.data();
 assert!(list(&d_now["books"]).iter().any(|x|x["id"]=="b_shared"),"global lorebook must survive expired card purge");
 assert!(list(&d_now["books"]).iter().any(|x|x["id"]=="b_linked"),"linked lorebook must survive expired card purge");
 assert!(!list(&d_now["cards"]).iter().any(|x|x["id"]=="c_exp1"||x["id"]=="c_exp2"));
 // Verify stream_parser linear O(N) & <think> strip
 let mut p=network::stream_parser::Parser::default();
 for _ in 0..5000{p.line(b"data: x")?;}
 assert_eq!(regex_engine::split("<think>secret</think>hello")["text"],"hello");
 // SO-P2-04: double-colon {{roll::2d6}} in Windows macro_engine
 let rolled:i64=m.expand("{{roll::2d6}}",true).parse()?;
 assert!((2..=12).contains(&rolled));
 assert_eq!(m.expand("{{roll::bad}}",true),"{{roll::bad}}");
 // SO-P2-06: multi-line pretty-printed SSE JSON with inner standalone `{` line
 let mut p2=network::stream_parser::Parser::default();
 for ln in [b"data: {" as &[u8],b"data:   \"candidates\": [",b"data:     {",b"data:       \"content\": {\"parts\": [{\"text\": \"Hello\"}]}",b"data:     }",b"data:   ]",b"data: }",b""]{p2.line(ln)?;}
 assert_eq!(p2.text,"Hello");
 // SO-P3-05: exporting probability < 100 resets useProbability to true
 let mut prob_book=st_codec::lore(&json!({"name":"P","entries":[{"uid":1,"key":["k"],"content":"v","useProbability":false,"probability":30}]}));
 prob_book["entries"][0]["probability"]=json!(50);
 let prob_exp=st_codec::export("books",&prob_book);
 assert_eq!(prob_exp["entries"][0]["useProbability"],true);
 Ok(())
}
#[test]fn custom_options_style_and_stacked_secondary_preset(){
 let primary=json!({
  "id":"p1","name":"主预设","isDefault":true,
  "blocks":[
   {"identifier":"main","name":"M","role":"SYSTEM","content":"PRIMARY_MAIN","enabled":true,"marker":"MAIN"},
   {"identifier":"hist","name":"H","role":"SYSTEM","content":"","enabled":true,"marker":"CHAT_HISTORY"},
   {"identifier":"post","name":"P","role":"SYSTEM","content":"DUP_TEXT","enabled":true,"marker":"POST_HISTORY"}
  ],
  "generationSettings":models::GenerationSettings::default()
 });
 let secondary=json!({
  "id":"p2","name":"文风叠加","isDefault":false,
  "blocks":[
   {"identifier":"m2","name":"主规则","role":"SYSTEM","content":"OVERLAY_STYLE_RULE","enabled":true,"marker":"MAIN"},
   {"identifier":"dup","name":"重复","role":"SYSTEM","content":"DUP_TEXT","enabled":true,"marker":"NONE"},
   {"identifier":"slot","name":"槽位","role":"SYSTEM","content":"SHOULD_NOT_SHOW","enabled":true,"marker":"CHAR_DESCRIPTION"},
   {"identifier":"dep","name":"深度","role":"SYSTEM","content":"OVERLAY_DEPTH_RULE","enabled":true,"marker":"NONE","injectionPosition":"IN_CHAT_DEPTH","injectionDepth":0}
  ],
  "generationSettings":models::GenerationSettings::default()
 });
 let d=json!({
  "cards":[{"id":"c","name":"A"}],
  "presets":[primary,secondary],
  "replies":[{"id":"r1","label":"简洁口语","promptText":"选项统一用口语短句"}],
  "variables":[{"chatId":"h","key":prompt_pipeline::EXTRA_PRESET_KEY,"value":"p2"}],
  "prefs":{"autoOptionsEnabled":true,"autoOptionsCount":4,"autoOptionsStyle":"custom","autoOptionsCustomPrompt":"偏悬疑试探","autoOptionsMaxChars":28,"autoOptionsDirectiveIds":["builtin_anti_impersonate","qr:r1"]},
  "nodes":[{"id":"n","chatId":"h","role":"USER","content":"hi"}]
 });
 let c=json!({"id":"h","characterId":"c","activeLeafNodeId":"n"});
 let a=prompt_pipeline::assemble(&d,&c,&V::Null);
 let msgs=list(&a["messages"]);
 let text=msgs.iter().map(|m|s(&m["content"])).collect::<Vec<_>>().join("\n");
 assert!(text.contains("PRIMARY_MAIN")&&text.contains("OVERLAY_STYLE_RULE")&&text.contains("OVERLAY_DEPTH_RULE"));
 assert!(!text.contains("SHOULD_NOT_SHOW"));
 assert_eq!(text.matches("DUP_TEXT").count(),1);
 assert!(text.contains("每项不超过 28 字")&&text.contains("偏悬疑试探")&&text.contains("严禁扮演我的角色")&&text.contains("选项统一用口语短句")&&text.contains("<options>选项1|选项2|选项3|选项4</options>"));
 assert!(list(&a["inspection"]["blocks"]).iter().any(|b|s(&b["source"]).starts_with("叠加预设 · 文风叠加")));
}
