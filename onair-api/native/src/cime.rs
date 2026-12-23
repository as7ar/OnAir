use crate::net::{self, number, text, Events, Protocol, Timing};
use serde_json::{json, Value};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

const BASE: &str = "https://ci.me/api/openapi";

/// Tokens that may rotate while the session runs.
struct Tokens {
    access: String,
    refresh: String,
}

/// Exchanges the one-time refresh token and reports the new pair.
async fn refresh(config: &Value, tokens: &mut Tokens, events: &Events) -> Result<(), String> {
    let id = text(&config["clientId"]);
    let secret = text(&config["clientSecret"]);
    if id.is_empty() || secret.is_empty() || tokens.refresh.is_empty() {
        return Err("auth: access token rejected and refresh is not configured".to_string());
    }
    let body = json!({ "grantType": "refresh_token", "clientId": id, "clientSecret": secret, "refreshToken": tokens.refresh });
    let request = net::http()?
        .post(format!("{BASE}/auth/v1/token"))
        .header("Content-Type", "application/json")
        .body(body.to_string());
    let response = net::fetch_json(request).await?;
    tokens.access = text(&response["content"]["accessToken"]);
    tokens.refresh = text(&response["content"]["refreshToken"]);
    events.emit(json!({ "type": "token", "accessToken": tokens.access, "refreshToken": tokens.refresh }));
    Ok(())
}

/// Creates a user session and returns its socket url.
async fn create(config: &Value, tokens: &mut Tokens, events: &Events) -> Result<String, String> {
    let endpoint = format!("{BASE}/open/v1/sessions/auth");
    let mut response = net::fetch_json(net::http()?.get(&endpoint).bearer_auth(&tokens.access)).await;
    if response.as_ref().is_err_and(|error| error.starts_with("status401")) {
        refresh(config, tokens, events).await?;
        response = net::fetch_json(net::http()?.get(&endpoint).bearer_auth(&tokens.access)).await;
    }
    let url = text(&response?["content"]["url"]);
    if url.is_empty() {
        return Err("session: url missing".to_string());
    }
    Ok(url)
}

/// Subscribes the session to the requested event types.
async fn subscribe(kinds: Vec<String>, session: String, access: String, events: Events, failed: Arc<AtomicBool>) {
    for kind in kinds {
        let Ok(client) = net::http() else { return };
        let request = client
            .post(format!("{BASE}/open/v1/sessions/events/subscribe/{kind}"))
            .query(&[("sessionKey", &session)])
            .bearer_auth(&access);
        if let Err(message) = net::fetch_json(request).await {
            events.error(format!("subscribe {kind}: {message}"));
            failed.store(true, Ordering::Relaxed);
        }
    }
}

struct Feed {
    events: Events,
    pending: Option<(Vec<String>, String, String)>,
    failed: Arc<AtomicBool>,
}

impl Protocol for Feed {
    fn on_open(&mut self) -> Vec<String> {
        if let Some((kinds, session, access)) = self.pending.take() {
            tokio::spawn(subscribe(kinds, session, access, self.events.clone(), self.failed.clone()));
        }
        Vec::new()
    }

    fn on_text(&mut self, raw: &str) -> Vec<String> {
        let Ok(body) = serde_json::from_str::<Value>(raw) else { return Vec::new() };
        let data = &body["data"];
        match body["event"].as_str() {
            Some("CHAT") => self.events.emit(json!({
                "type": "chat", "channelId": text(&data["channelId"]),
                "senderId": text(&data["senderChannelId"]), "nickname": text(&data["profile"]["nickname"]),
                "message": text(&data["content"]), "time": text(&data["messageTime"])
            })),
            Some("DONATION") => self.events.emit(json!({
                "type": "donation", "donationType": text(&data["donationType"]),
                "channelId": text(&data["channelId"]), "senderId": text(&data["donatorChannelId"]),
                "nickname": text(&data["donatorNickname"]), "amount": number(&data["payAmountNumber"]),
                "message": text(&data["donationText"])
            })),
            Some("SUBSCRIPTION") => self.events.emit(json!({
                "type": "subscribe", "channelId": text(&data["channelId"]),
                "senderId": text(&data["subscriberChannelId"]), "nickname": text(&data["subscriberChannelName"]),
                "month": number(&data["month"]), "tier": number(&data["tierNo"]),
                "tierName": text(&data["tierName"]), "message": text(&data["subscriptionText"])
            })),
            _ => {}
        }
        Vec::new()
    }

    fn should_leave(&mut self) -> bool {
        self.failed.load(Ordering::Relaxed)
    }
}

/// Keeps a CIME user session, reusing its url until it expires.
pub async fn run(config: Value, events: Events) {
    let kinds: Vec<String> = config["events"].as_array().into_iter().flatten().map(text).collect();
    let tokens = tokio::sync::Mutex::new(Tokens { access: text(&config["accessToken"]), refresh: text(&config["refreshToken"]) });
    let cached: Mutex<Option<(String, Instant)>> = Mutex::new(None);
    let timing = Timing {
        idle: Duration::from_secs(150),
        ping_frame: None,
        ping_text: Some((Duration::from_secs(60), r#"{"type":"PING"}"#.to_string())),
        max_age: Some(Duration::from_secs(110 * 60)),
    };
    net::supervise(events.clone(), || async {
        let mut tokens = tokens.lock().await;
        let reused = cached.lock().ok().and_then(|slot| slot.clone()).filter(|(_, at)| at.elapsed() < Duration::from_secs(11 * 3600));
        let fresh = reused.is_none();
        let (url, created) = match reused {
            Some(found) => found,
            None => (create(&config, &mut tokens, &events).await?, Instant::now()),
        };
        let parsed = reqwest::Url::parse(&url).map_err(|error| format!("session: {error}"))?;
        let session = parsed.query_pairs().find(|(key, _)| key == "sessionKey").map(|(_, value)| value.into_owned()).ok_or("session: key missing")?;
        let failed = Arc::new(AtomicBool::new(false));
        let pending = fresh.then(|| (kinds.clone(), session, tokens.access.clone()));
        let mut feed = Feed { events: events.clone(), pending, failed: failed.clone() };
        drop(tokens);
        let result = net::socket(&url, &timing, &events, &mut feed).await;
        let keep = result.is_ok() || !result.as_ref().is_err_and(|error| error.starts_with("connect failed"));
        if let Ok(mut slot) = cached.lock() {
            *slot = (keep && !failed.load(Ordering::Relaxed)).then_some((url, created));
        }
        result
    })
    .await
}
