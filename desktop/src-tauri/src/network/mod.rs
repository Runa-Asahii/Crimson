use crate::*;
pub mod security;pub mod sampler_filter;pub mod stream_parser;pub mod providers;pub mod image_gen;pub mod lan_scanner;pub mod extension_installer;pub mod tts;pub mod app_update;
pub fn endpoint(p:&V)->&str{s(&p["baseUrl"]).trim().trim_end_matches('/')}
pub fn join(base:&str,route:&str)->String{let base=base.trim_end_matches('/');let path=if base.ends_with("/v1"){route.strip_prefix("/v1").unwrap_or(route)}else{route};format!("{base}{path}")}
