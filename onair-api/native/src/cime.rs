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

/// Returns the API root. Tests point it at a local server.
fn base(config: &Value) -> String {
    config["baseUrl"].as_str().unwrap_or(BASE).to_string()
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
        .post(format!("{}/auth/v1/token", base(config)))
        .header("Content-Type", "application/json")
        .body(body.to_string());
    let sink = events.clone();
    let exchange = tokio::spawn(async move {
        let response = net::fetch_json(request).await?;
        let access = text(&response["content"]["accessToken"]);
        let refresh = text(&response["content"]["refreshToken"]);
        if access.is_empty() || refresh.is_empty() {
            return Err("auth: token response is incomplete".to_string());
        }
        sink.emit(json!({ "type": "token", "accessToken": access, "refreshToken": refresh }));
        Ok((access, refresh))
    });
    (tokens.access, tokens.refresh) = exchange.await.map_err(|error| format!("auth: {error}"))??;
    Ok(())
}

/// Creates a user session and returns its socket url.
async fn create(config: &Value, tokens: &mut Tokens, events: &Events) -> Result<String, String> {
    let endpoint = format!("{}/open/v1/sessions/auth", base(config));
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

/// State of the subscriptions of one socket session.
#[derive(Default)]
struct Status {
    done: AtomicBool,
    failed: AtomicBool,
}

/// What to subscribe once the socket is open.
struct Request {
    base: String,
    kinds: Vec<String>,
    session: String,
    access: String,
}

/// Subscribes the session. A missing scope only skips that kind, other failures retry.
async fn subscribe(request: Request, events: Events, status: Arc<Status>) {
    let mut accepted = 0;
    for kind in &request.kinds {
        let client = match net::http() {
            Ok(client) => client,
            Err(message) => {
                events.error(format!("subscribe {kind}: {message}"));
                status.failed.store(true, Ordering::Relaxed);
                return;
            }
        };
        let call = client
            .post(format!("{}/open/v1/sessions/events/subscribe/{kind}", request.base))
            .query(&[("sessionKey", &request.session)])
            .bearer_auth(&request.access);
        let Err(message) = net::fetch_json(call).await else {
            accepted += 1;
            continue;
        };
        events.error(format!("subscribe {kind}: {message}"));
        if !message.contains("Insufficient scope") {
            status.failed.store(true, Ordering::Relaxed);
            return;
        }
    }
    status.done.store(accepted > 0, Ordering::Relaxed);
    status.failed.store(accepted == 0, Ordering::Relaxed);
}

struct Feed {
    events: Events,
    pending: Option<Request>,
    status: Arc<Status>,
}

impl Protocol for Feed {
    fn on_open(&mut self) -> Vec<String> {
        if let Some(request) = self.pending.take() {
            tokio::spawn(subscribe(request, self.events.clone(), self.status.clone()));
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
        self.status.failed.load(Ordering::Relaxed)
    }
}

/// Session url that can be reused until it expires.
#[derive(Clone)]
struct Cached {
    url: String,
    created: Instant,
    status: Arc<Status>,
}

/// Keeps a CIME user session, reusing its url until it expires.
pub async fn run(config: Value, events: Events) {
    let kinds: Vec<String> = config["events"].as_array().into_iter().flatten().map(text).collect();
    let tokens = tokio::sync::Mutex::new(Tokens { access: text(&config["accessToken"]), refresh: text(&config["refreshToken"]) });
    let cache: Mutex<Option<Cached>> = Mutex::new(None);
    let timing = Timing {
        idle: Duration::from_secs(150),
        ping_frame: None,
        ping_text: Some((Duration::from_secs(60), r#"{"type":"PING"}"#.to_string())),
        max_age: Some(Duration::from_secs(110 * 60)),
    };
    net::supervise(events.clone(), || async {
        let mut tokens = tokens.lock().await;
        let reused = cache.lock().ok().and_then(|mut slot| slot.take()).filter(|found| found.created.elapsed() < Duration::from_secs(11 * 3600));
        let cached = match reused {
            Some(found) => found,
            None => Cached { url: create(&config, &mut tokens, &events).await?, created: Instant::now(), status: Arc::default() },
        };
        let parsed = reqwest::Url::parse(&cached.url).map_err(|error| format!("session: {error}"))?;
        let session = parsed.query_pairs().find(|(key, _)| key == "sessionKey").map(|(_, value)| value.into_owned()).ok_or("session: key missing")?;
        let pending = (!cached.status.done.load(Ordering::Relaxed))
            .then(|| Request { base: base(&config), kinds: kinds.clone(), session, access: tokens.access.clone() });
        let mut feed = Feed { events: events.clone(), pending, status: cached.status.clone() };
        drop(tokens);
        let result = net::socket(&cached.url, &timing, &events, &mut feed).await;
        let broken = result.as_ref().is_err_and(|error| error.starts_with("connect failed"));
        if !broken && !cached.status.failed.load(Ordering::Relaxed) {
            if let Ok(mut slot) = cache.lock() {
                *slot = Some(cached);
            }
        }
        result
    })
    .await
}
