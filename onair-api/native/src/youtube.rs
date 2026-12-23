use crate::net::{self, number, text, Events};
use serde_json::{json, Value};
use std::collections::{HashSet, VecDeque};
use std::time::Duration;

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

/// Position in a live chat and the ids already delivered.
struct Cursor {
    chat: String,
    page: String,
    primed: bool,
    seen: HashSet<String>,
    order: VecDeque<String>,
}

impl Cursor {
    fn new(chat: String) -> Self {
        Cursor { chat, page: String::new(), primed: false, seen: HashSet::new(), order: VecDeque::new() }
    }

    /// Switches chats. A page token is only valid for the chat that issued it.
    fn switch(&mut self, chat: String) {
        if chat == self.chat {
            return;
        }
        self.chat = chat;
        self.page.clear();
        self.primed = false;
        self.seen.clear();
        self.order.clear();
    }

    /// Returns unseen events. The very first page is history and is only remembered.
    fn accept(&mut self, body: &Value) -> Vec<Value> {
        let mut events = Vec::new();
        for item in body["items"].as_array().into_iter().flatten() {
            let id = text(&item["id"]);
            if !id.is_empty() {
                if !self.seen.insert(id.clone()) {
                    continue;
                }
                self.order.push_back(id);
            }
            if self.primed {
                events.extend(event(item));
            }
        }
        while self.order.len() > 5000 {
            if let Some(old) = self.order.pop_front() {
                self.seen.remove(&old);
            }
        }
        self.primed = true;
        self.page = text(&body["nextPageToken"]);
        events
    }
}

/// Polls the live chat until it ends.
pub async fn run(config: Value, events: Events) {
    let key = text(&config["key"]);
    let mut cursor = Cursor::new(text(&config["chat"]));
    let minimum = config["interval"].as_u64().unwrap_or(5000);
    let mut delay = minimum;
    events.emit(json!({ "type": "open" }));
    loop {
        let mut query = vec![("liveChatId", cursor.chat.as_str()), ("part", "snippet,authorDetails")];
        if !cursor.page.is_empty() {
            query.push(("pageToken", cursor.page.as_str()));
        }
        match get("liveChat/messages", &key, &query).await {
            Ok(body) => {
                cursor.accept(&body).into_iter().for_each(|value| events.emit(value));
                delay = body["pollingIntervalMillis"].as_u64().unwrap_or(0).max(minimum);
            }
            Err(message) => {
                events.error(&message);
                if message.starts_with("apikey:") {
                    break;
                }
                if message.starts_with("quota:") {
                    delay = 3_600_000;
                } else {
                    delay = (delay * 2).min(60_000);
                    if message.starts_with("page:") {
                        cursor.page.clear();
                    }
                    let found = prepare(&config).await.map(|value| text(&value));
                    let same = found.as_ref().map_or(true, |chat| *chat == cursor.chat);
                    if message.starts_with("ended:") && same {
                        break;
                    }
                    if let Ok(chat) = found {
                        cursor.switch(chat);
                    }
                }
            }
        }
        tokio::time::sleep(Duration::from_millis(delay)).await;
    }
    events.emit(json!({ "type": "disconnected" }));
}

#[cfg(test)]
mod tests {
    use super::*;

    fn forbidden(reason: &str) -> String {
        format!("status403: {}", json!({ "error": { "errors": [{ "reason": reason }] } }))
    }

    #[test]
    fn classifies_by_reason_not_status() {
        for (reason, code) in [("quotaExceeded", "quota:"), ("keyInvalid", "apikey:"), ("liveChatEnded", "ended:"), ("liveChatNotFound", "ended:")] {
            assert!(classify(forbidden(reason)).starts_with(code), "{reason}");
        }
        assert!(classify(forbidden("forbidden")).starts_with("status403:"));
    }

    fn page(id: &str, token: &str) -> Value {
        json!({ "nextPageToken": token, "items": [{ "id": id, "snippet": { "type": "textMessageEvent", "displayMessage": "안녕 🎉" }, "authorDetails": {} }] })
    }

    #[test]
    fn skips_history_and_resets_token_on_new_chat() {
        let mut cursor = Cursor::new("a".into());
        assert!(cursor.accept(&page("1", "t1")).is_empty());
        assert_eq!(cursor.accept(&page("2", "t2"))[0]["message"], "안녕 🎉");
        cursor.switch("a".into());
        assert_eq!(cursor.page, "t2");
        cursor.switch("b".into());
        assert_eq!(cursor.page, "");
        assert!(cursor.accept(&page("3", "t3")).is_empty());
        assert_eq!(cursor.accept(&page("4", "t4"))[0]["message"], "안녕 🎉");
        assert!(cursor.accept(&page("4", "t5")).is_empty());
    }

    #[test]
    fn converts_super_chat_amount() {
        let item = json!({ "snippet": { "type": "superChatEvent", "superChatDetails": { "amountMicros": "10000000000", "currency": "KRW" } } });
        assert_eq!(event(&item).unwrap()["amount"], "10000");
    }
}
