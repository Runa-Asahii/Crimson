use crate::*;

pub fn doctor(msg:&str)->&'static str{let text=msg.to_lowercase();for(keys,hint)in [
 ("econnrefused|connectexception|connection refused","服务拒绝连接，请检查服务是否启动、端口和局域网监听地址。"),
 ("timeout|timed out|deadline","连接超时，请检查防火墙、网络或增加首字超时。"),
 ("404","检查接口路径与 /v1 前缀。"),
 ("401|403|402","检查 API Key、账户额度和模型访问权限。"),
 ("unsupported|parameter|unknown field","服务拒绝参数，检查采样器兼容性与额外请求体。"),
 ("400|422","检查模型名、消息格式与上下文长度。"),
 ("429","请求过快或额度不足，请稍后重试。")]{if keys.split('|').any(|k|text.contains(k)){return hint}}
 "请核对服务地址、模型权限和运行状态。"
}
pub fn repair(input:&str)->Result<V>{
 let clean=super::re("(?is)<think>.*?</think>").replace_all(input,"");
 let body=super::re(r"(?is)```(?:json)?\s*(\{.*?\})\s*```").captures(&clean).and_then(|c|c.get(1)).map(|m|m.as_str()).unwrap_or(&clean);
 let start=body.find('{').context("未找到 JSON")?;
 let mut quoted=false;let mut escape=false;let mut level=0;let mut out=String::new();
 for c in body[start..].chars(){if escape{escape=false}else if quoted&&c=='\\'{escape=true}else if c=='"'{quoted=!quoted}
 if !quoted{match c{'{'=>level+=1,'}'=>level-=1,_=>{}}if c=='}'||c==']'{while out.ends_with(char::is_whitespace){out.pop();}if out.ends_with(','){out.pop();}}}
 out.push(c);if level==0{break}}
 let mut v:V=serde_json::from_str(&out)?;
 if let Some(ts)=v.get("tags").and_then(V::as_str).map(str::to_owned){
  let arr:Vec<V>=ts.split([',','，','\n']).map(|x|x.trim()).filter(|x|!x.is_empty()).map(|x|json!(x)).collect();
  v["tags"]=V::Array(arr);
 }
 Ok(v)
}
pub fn prompt(tool:&str,idea:&str)->String{let keys=match tool{"捏卡"=>"name, description, personality, scenario, first_mes, mes_example, tags, alternate_greetings","文风调优"=>"main, post_history, temperature, top_p, min_p, repetition_penalty",_=>"cause, solution, analysis, suggestion"};
 format!("请根据需求完成{tool}。仅输出 JSON 对象，字段为 {keys}。不要在结果中包含 API 密钥。\n{idea}")}
pub fn diff(old:&V,new:&V)->V{
 let mut out=json!({});
 if let Some(map)=new.as_object(){for(k,v)in map{if old[k]!=*v{out[k]=json!({"before":old[k],"after":v})}}}
 out
}
