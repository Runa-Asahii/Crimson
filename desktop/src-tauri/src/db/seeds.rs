use crate::*;

pub fn preset(novel:bool)->V{
 let mut base:V=serde_json::from_str(include_str!("defaults.json")).unwrap();
 for block in base["blocks"].as_array_mut().unwrap(){let mut def=json!(models::PromptBlock::default());merge(&mut def,block);*block=def}
 base["blocks"][0]["content"]=base["intro"][(!novel)as usize].clone();
 let mut x=json!(models::PromptPreset::default());merge(&mut x,&json!({"id":uid(),"isDefault":!novel,"name":if novel{"细腻轻小说叙事"}else{"通用沉浸剧场"},"updatedAt":now(),"blocks":base["blocks"]}));x
}
pub fn initialize(d:&mut V){
 if list(&d["presets"]).is_empty(){d["presets"]=json!([preset(false),preset(true)])}
 if list(&d["personas"]).is_empty(){d["personas"]=json!([{"id":uid(),"name":"我","isDefault":true,"updatedAt":now()}])}
 if !b(&d["prefs"]["ready"])&&list(&d["replies"]).is_empty(){d["replies"]=json!([{"id":uid(),"label":"掷骰","promptText":"/roll d20","autoSend":true},{"id":uid(),"label":"继续","promptText":"/trigger","order":1,"autoSend":true}])}
}
pub fn cover(root:&Path,style:i64)->Result<String>{
 let mut img=image::RgbImage::new(720,960);let colors=[[167,65,107],[30,124,150],[110,70,165],[147,93,55],[51,113,90]];
 let [r,g,b]=colors[style.rem_euclid(5)as usize];
 for(x,y,p)in img.enumerate_pixels_mut(){let(x,y)=(x as i32,y as i32);let t=(x+y)as f32/1550.;
 let mut c=[r,g,b].map(|u| (18.+t*u as f32)as u8);
 if (x-456).pow(2)+(y-321).pow(2)<43560 &&(x-388).pow(2)+(y-267).pow(2)>40000|| (x*83+y*197)%4001==0&&y<600{c=[255,220,177]}
 if y>670-(x/47*89)%165{c=[34,25,51];if x%47<31&&x%12<4&&y%27<11&&(x/12+y/27)%3==1{c=[132,87,95]}}
 if ((x-365).pow(2)*2+(y-449).pow(2)<24100)||(y>520&&y<714&&(x-360).abs()<62)||(y>649&&(x-360).pow(2)+(y-970).pow(2)/2<49700){c=[17,14,33]}
 if y>652&&(x-372).abs()<(850-y)/3 {c=[243,211,192]}
 *p=image::Rgb(c)}
 let mut buf=std::io::Cursor::new(vec![]);img.write_to(&mut buf,image::ImageFormat::Png)?;super::media::media(root,&buf.into_inner(),"image")
}
pub fn demo(store:&super::Store)->Result<V>{
 let id=uid();let book=uid();let avatar=cover(&store.root,0)?;
 store.edit(|d|{
 super::put(d,"books",json!({"id":book,"name":"夜航酒吧","entries":[{"uid":1,"keys":["雨","伞"],"comment":"遗失的雨伞","content":"吧台下放着一把深蓝旧伞，伞柄刻着一行坐标。","enabled":true},{"uid":2,"keys":["唱片","音乐"],"comment":"最后一首歌","content":"每晚打烊前会播放一张没有署名的爵士唱片。","enabled":true}],"updatedAt":now()}))?;
 super::put(d,"scripts",json!({"id":uid(),"scriptName":"地点与时间","scopedCharacterId":id,"findRegex":r"/^\[([^\]|]+)\| ([\d:]+)\]/","replaceString":"<div style='padding:10px;border:1px solid #8B7CF6;border-radius:12px'>⌖ $1　◷ $2</div>","placement":["AI_OUTPUT"]}))?;
 super::put(d,"cards",json!({"id":id,"name":"凌夜","description":"Bar Route 吧台侍者。话不多，却记得每一位客人的故事。","personality":"温和、机敏，偶尔说些冷笑话。","scenario":"河畔的夜航酒吧，窗外有灯船经过。","firstMessage":"[夜航吧台 | 23:47]\n*凌夜递来一条干毛巾。* “雨这么大，{{user}}，要听个关于伞的故事吗？”<options>接过毛巾|问他伞的来历|望向窗外</options>","alternateGreetings":["[唱片架旁 | 01:12]\n*唱针轻轻落下。* “今晚最后一首。你听过这张唱片吗？”<options>靠近听听|点一首歌|说出熟悉的旋律</options>"],"greetingTitles":{"0":"骤雨来客","1":"打烊前的爵士"},"tags":["都市","演示"],"avatarPath":avatar,"creator":"Bar Route","embeddedLorebookId":book,"createdAt":now(),"updatedAt":now()}))?;
 d["prefs"]["ready"]=json!(true);Ok(json!(id))})
}
