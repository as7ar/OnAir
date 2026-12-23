use crate::net::{self, number, text, Events};
use serde_json::{json, Value};
use std::time::Duration;

const API: &str = "https://www.googleapis.com/youtube/v3";

/// Calls one YouTube Data API resource.
async fn get(resource: &str, key: &str, query: &[(&str, &str)]) -> Result<Value, String> {
    let request = net::http()?.get(format!("{API}/{resource}")).header("X-Goog-Api-Key", key).query(query);
    net::fetch_json(request).await
}

/// Validates the key and resolves the live chat id of a video.
pub async fn prepare(config: &Value) -> Result<Value, String> {
    let key = text(&config["key"]);
    let video = text(&config["video"]);
    let body = get("videos", &key, &[("part", "liveStreamingDetails"), ("id", &video)]).await.map_err(|error| {
        let invalid = error.contains("API key not valid") || error.contains("API_KEY_INVALID") || error.starts_with("status403");
        if invalid { format!("apikey: {error}") } else { error }
    })?;
    let item = body["items"].get(0).ok_or("video: not found")?;
    let chat = text(&item["liveStreamingDetails"]["activeLiveChatId"]);
    if chat.is_empty() {
        return Err("chat: no active live chat".to_string());
    }
    Ok(Value::String(chat))
}

/// Returns the channel that owns a video.
pub async fn channel(config: &Value) -> Result<Value, String> {
    let key = text(&config["key"]);
    let video = text(&config["video"]);
    let videos = get("videos", &key, &[("part", "snippet"), ("id", &video)]).await?;
    let owner = text(&videos["items"][0]["snippet"]["channelId"]);
    let channels = get("channels", &key, &[("part", "snippet,statistics"), ("id", &owner)]).await?;
    let item = channels["items"].get(0).ok_or("channel: not found")?;
    Ok(json!({
        "name": text(&item["snippet"]["title"]),
        "subscribers": text(&item["statistics"]["subscriberCount"])
    }))
}

/// Converts one chat item to an event.
fn event(item: &Value) -> Option<Value> {
    let snippet = &item["snippet"];
    let author = &item["authorDetails"];
    let mut base = json!({
        "author": text(&author["displayName"]),
        "authorId": text(&author["channelId"]),
        "timestamp": text(&snippet["publishedAt"])
    });
    let (kind, details) = match snippet["type"].as_str()? {
        "textMessageEvent" => {
            base["message"] = json!(text(&snippet["displayMessage"]));
            base["type"] = json!("chat");
            return Some(base);
        }
        "superChatEvent" => ("superchat", &snippet["superChatDetails"]),
        "superStickerEvent" => ("supersticker", &snippet["superStickerDetails"]),
        _ => return None,
    };
    let amount = number(&details["amountMicros"]) as f64 / 1_000_000.0;
    base["type"] = json!(kind);
    base["amount"] = json!(amount.to_string());
    base["currency"] = json!(text(&details["currency"]));
    base["message"] = json!(text(&details["userComment"]));
    base["sticker"] = json!(text(&details["superStickerMetadata"]["stickerId"]));
    Some(base)
}

/// Polls the live chat, skipping the history returned by the first page.
pub async fn run(config: Value, events: Events) {
    let key = text(&config["key"]);
    let mut chat = text(&config["chat"]);
    let minimum = config["interval"].as_u64().unwrap_or(5000);
    let mut page = String::new();
    let mut delay = minimum;
    events.emit(json!({ "type": "open" }));
    loop {
        let mut query = vec![("liveChatId", chat.as_str()), ("part", "snippet,authorDetails")];
        if !page.is_empty() {
            query.push(("pageToken", page.as_str()));
        }
        match get("liveChat/messages", &key, &query).await {
            Ok(body) => {
                if !page.is_empty() {
                    body["items"].as_array().into_iter().flatten().filter_map(event).for_each(|value| events.emit(value));
                }
                page = text(&body["nextPageToken"]);
                delay = body["pollingIntervalMillis"].as_u64().unwrap_or(0).max(minimum);
            }
            Err(message) => {
                events.error(&message);
                if message.contains("liveChatEnded") || message.contains("liveChatNotFound") {
                    break;
                }
                if message.contains("quotaExceeded") {
                    delay = 3_600_000;
                } else {
                    delay = (delay * 2).min(60_000);
                    if let Ok(found) = prepare(&config).await {
                        chat = text(&found);
                    }
                }
            }
        }
        tokio::time::sleep(Duration::from_millis(delay)).await;
    }
    events.emit(json!({ "type": "disconnected" }));
}
