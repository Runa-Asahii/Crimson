#![recursion_limit="512"]
pub mod models;
pub mod crypto;
pub mod db;
pub mod sync;
pub mod engine;
pub mod network;
pub mod service;
pub mod commands;
use serde_json::{Value as V,json};
use anyhow::{Result,ensure,bail,Context};
use std::{path::{Path,PathBuf},fs,sync::Arc,collections::{HashMap,HashSet,BTreeMap}};
pub fn now()->i64{chrono::Utc::now().timestamp_millis()}
pub fn uid()->String{uuid::Uuid::new_v4().to_string()}
pub fn s(v:&V)->&str{v.as_str().unwrap_or("")}
pub fn num(v:&V,n:i64)->i64{v.as_i64().or_else(||v.as_f64().map(|x|x as i64)).or_else(||s(v).parse::<f64>().ok().map(|x|x as i64)).unwrap_or(n)}
pub fn fnum(v:&V,n:f64)->f64{v.as_f64().or_else(||v.as_i64().map(|x|x as f64)).or_else(||s(v).parse::<f64>().ok()).unwrap_or(n)}
pub fn b(v:&V)->bool{v.as_bool().unwrap_or(matches!(s(v),"true"|"1")||v==1)}
pub fn list(v:&V)->&[V]{v.as_array().map(Vec::as_slice).unwrap_or_default()}
pub fn sha(data:impl AsRef<[u8]>)->String{use sha2::Digest;hex::encode(sha2::Sha256::digest(data))}
pub fn merge(base:&mut V,extra:&V){if let (Some(map),Some(patch))=(base.as_object_mut(),extra.as_object()){for (k,v) in patch{merge(map.entry(k).or_insert(V::Null),v)}}else{*base=extra.clone()}}
pub fn run(){commands::run()}
