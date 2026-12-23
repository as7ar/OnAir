use crate::net::{self, text};
use serde_json::{json, Value};

/// Reads the login data embedded in a Weflab page.
pub async fn login(config: &Value) -> Result<Value, String> {
    let key = config["key"].as_str().ok_or("config: key missing")?;
    let page = net::http()?
        .get(format!("https://weflab.com/page/{key}"))
        .send()
        .await
        .map_err(|error| format!("http: {}", error.without_url()))?
        .text()
        .await
        .map_err(|error| format!("http: {}", error.without_url()))?;
    let start = page.find("loginData = {").ok_or("token: loginData not found")?;
    let body = &page[start + "loginData = ".len()..];
    let data = serde_json::Deserializer::from_str(body)
        .into_iter::<Value>()
        .next()
        .and_then(Result::ok)
        .ok_or("json: invalid loginData")?;
    if text(&data["idx"]).is_empty() {
        return Err("token: idx not found".to_string());
    }
    Ok(json!({
        "loginType": text(&data["login_type"]),
        "idx": text(&data["idx"]),
        "userid": text(&data["userid"]),
        "name": text(&data["user"]["name"]),
        "email": text(&data["user"]["email"]),
        "mobile": data["mobile"].as_bool().unwrap_or(false),
        "ios": data["ios"].as_bool().unwrap_or(false)
    }))
}

