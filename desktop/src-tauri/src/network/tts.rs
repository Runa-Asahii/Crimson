use crate::*;

use std::{io::Write,process::{Command,Stdio},os::windows::process::CommandExt,sync::atomic::Ordering};
fn kill_child(mut child:std::process::Child){
 let _=child.kill();
 let _=std::thread::spawn(move||{let _=child.wait();});
}
pub fn stop(store:&db::Store){
 store.speech_seq.fetch_add(1,Ordering::SeqCst);
 if let Some(child)=store.speech.lock().take(){kill_child(child);}
}
pub async fn speak(store:&db::Store,text:&str)->Result<V>{
 let my_seq=store.speech_seq.fetch_add(1,Ordering::SeqCst)+1;
 if let Some(child)=store.speech.lock().take(){kill_child(child);}
 let mut p=store.read(|d|d["prefs"]["ttsConfig"].clone());
 let cleaned=engine::macro_engine::DisplayMacroExpander::preview(text);
 let mut text=if b(&p["dialogueOnly"]){
  let q=engine::re("[“「『\"](.*?)[”」』\"]").captures_iter(&cleaned).map(|x|x[1].trim().to_string()).filter(|x|!x.is_empty()).collect::<Vec<_>>().join("。");
  if q.is_empty(){cleaned}else{q}
 }else{cleaned};
 text=text.trim().chars().take(4096).collect();
 ensure!(!text.is_empty(),"无可朗读文本");
 if p["engineType"]=="OPENAI_COMPAT"{
  p["baseUrl"]=p["openAiBaseUrl"].clone();
  let base=super::endpoint(&p);
  let url=if base.ends_with("/audio/speech"){base.to_owned()}else{super::join(base,"/v1/audio/speech")};
  let speed=p["speechRate"].as_f64().unwrap_or(1.0).clamp(0.25,4.0);
  let req=super::security::request(&p,&url,true)?.json(&json!({"model":p["openAiModel"],"voice":p["openAiVoice"],"speed":speed,"response_format":"mp3","input":text}));
  return Ok(json!(sync::crypto_envelope::enc(super::security::read(req.send().await?,25*1024*1024).await?)))
 }
 let rate=((p["speechRate"].as_f64().unwrap_or(1.)-1.)*6.).clamp(-10.,10.)as i32;
 let child=tokio::task::spawn_blocking(move||->Result<std::process::Child>{
  let mut c=Command::new("powershell.exe").args(["-NoProfile","-NonInteractive","-Command",r#"[Console]::InputEncoding=[Text.Encoding]::UTF8;Add-Type -AssemblyName System.Speech;$s=New-Object System.Speech.Synthesis.SpeechSynthesizer;$s.Rate=[int]$env:BR_RATE;$s.Speak([Console]::In.ReadToEnd());$s.Dispose()"#]).env("BR_RATE",rate.to_string()).creation_flags(0x08000000).stdin(Stdio::piped()).stdout(Stdio::null()).stderr(Stdio::null()).spawn()?;
  if let Some(mut stdin)=c.stdin.take(){if let Err(e)=stdin.write_all(text.as_bytes()){kill_child(c);return Err(e.into());}}
  Ok(c)
 }).await??;
 if store.speech_seq.load(Ordering::SeqCst)!=my_seq{
  kill_child(child);
  return Ok(V::Null);
 }
 let prev=store.speech.lock().replace(child);
 if let Some(old)=prev{kill_child(old);}
 Ok(V::Null)
}
