use crate::net::{self, text};
use serde_json::{json, Value};

const API: &str = "https://www.googleapis.com/youtube/v3";

/// Calls one YouTube Data API resource.
async fn get(resource: &str, key: &str, query: &[(&str, &str)]) -> Result<Value, String> {
    let request = net::http()?.get(format!("{API}/{resource}")).header("X-Goog-Api-Key", key).query(query);
    net::fetch_json(request).await.map_err(classify)
}

/// Prefixes an API error with its category, based on the reason Google reports.
fn classify(error: String) -> String {
    let body = net::error_body(&error);
    let reasons: Vec<&str> = ["errors", "details"]
        .iter()
        .filter_map(|key| body["error"][*key].as_array())
        .flatten()
        .filter_map(|item| item["reason"].as_str())
        .collect();
    let has = |names: &[&str]| reasons.iter().any(|reason| names.contains(reason));
    let code = if has(&["keyInvalid", "API_KEY_INVALID", "keyExpired", "API_KEY_EXPIRED"]) {
        "apikey"
    } else if has(&["quotaExceeded", "dailyLimitExceeded", "RATE_LIMIT_EXCEEDED", "rateLimitExceeded"]) {
        "quota"
    } else if has(&["liveChatEnded", "liveChatNotFound", "liveChatDisabled"]) {
        "ended"
    } else if has(&["pageTokenInvalid", "invalidPageToken"]) {
        "page"
    } else {
        return error;
    };
    format!("{code}: {error}")
}

/// Validates the key and resolves the live chat id of a video.
pub async fn prepare(config: &Value) -> Result<Value, String> {
    let key = text(&config["key"]);
    let video = text(&config["video"]);
    let body = get("videos", &key, &[("part", "liveStreamingDetails"), ("id", &video)]).await?;
    let item = body["items"].get(0).ok_or("video: not found")?;
    let chat = text(&item["liveStreamingDetails"]["activeLiveChatId"]);
    if chat.is_empty() {
        return Err("chat: no active live chat".to_string());
    }
    Ok(Value::String(chat))
}

