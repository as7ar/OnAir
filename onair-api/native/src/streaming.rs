use crate::net::{self, number, text, Events};
use serde_json::{json, Value};
use streaming_rs::{Connection, Event};
use streaming_rs::{cime, soop, toonation, weflab, twitch, youtube};
use std::future::Future;
use std::sync::{Arc, Mutex};
use std::time::Duration;

const HELIX: &str = "https://api.twitch.tv/helix";

/// Validated credentials and the target channel.
#[derive(Clone)]
struct Account {
    token: String,
    client_id: String,
    login: String,
    channel_id: String,
    channel_login: String,
}

impl Account {
    /// Adds Helix authentication headers.
    fn sign(&self, request: reqwest::RequestBuilder) -> reqwest::RequestBuilder {
        request.bearer_auth(&self.token).header("Client-Id", &self.client_id)
    }

    /// Validates the token and resolves a channel given by id or login.
    async fn load(config: &Value) -> Result<Self, String> {
        let token = text(&config["token"]).trim_start_matches("oauth:").to_string();
        let channel = text(&config["channel"]);
        if token.is_empty() || channel.is_empty() {
            return Err("config: token or channel missing".to_string());
        }
        let valid = net::fetch_json(net::http()?.get("https://id.twitch.tv/oauth2/validate").bearer_auth(&token)).await?;
        let mut account = Account {
            token,
            client_id: text(&valid["client_id"]),
            login: text(&valid["login"]),
            channel_id: String::new(),
            channel_login: String::new(),
        };
        let key = if channel.chars().all(|c| c.is_ascii_digit()) { "id" } else { "login" };
        let users = net::fetch_json(account.sign(net::http()?.get(format!("{HELIX}/users")).query(&[(key, &channel)]))).await?;
        let user = users["data"].get(0).ok_or("channel: not found")?;
        account.channel_id = text(&user["id"]);
        account.channel_login = text(&user["login"]);
        Ok(account)
    }
}

/// Returns the requested channel fact: name, followers or live.
pub async fn twitch_info(config: &Value) -> Result<Value, String> {
    let account = Account::load(config).await?;
    match config["field"].as_str() {
        Some("name") => Ok(json!(account.channel_login)),
        Some("followers") => {
            let request = net::http()?.get(format!("{HELIX}/channels/followers")).query(&[("broadcaster_id", &account.channel_id)]);
            Ok(json!(number(&net::fetch_json(account.sign(request)).await?["total"])))
        }
        Some("live") => {
            let request = net::http()?.get(format!("{HELIX}/streams")).query(&[("user_id", &account.channel_id)]);
            let streams = net::fetch_json(account.sign(request)).await?;
            Ok(json!(streams["data"].as_array().is_some_and(|list| !list.is_empty())))
        }
        _ => Err("config: unknown field".to_string()),
    }
}


/// Retries initial connection failures unless credentials or arguments are invalid.
async fn connect<T, F, Fut>(events: &Events, mut open: F) -> Option<T>
where
    F: FnMut() -> Fut,
    Fut: Future<Output = streaming_rs::Result<T>>,
{
    let mut delay = 1;
    loop {
        match open().await {
            Ok(connection) => return Some(connection),
            Err(error) => {
                events.error(&error);
                events.emit(json!({"type": "disconnected"}));
                if error.is_fatal() {
                    return None;
                }
                tokio::time::sleep(Duration::from_secs(delay)).await;
                delay = (delay * 2).min(60);
            }
        }
    }
}

/// Translates library events into the existing JVM event format.
async fn forward<T: Send + 'static, C: Send + 'static>(
    mut connection: Connection<T, C>,
    events: &Events,
    convert: impl Fn(T) -> Value,
) {
    while let Some(event) = connection.next().await {
        match event {
            Event::Connected { .. } => events.emit(json!({"type": "open"})),
            Event::Message(message) => events.emit(convert(message)),
            Event::Error(error) => events.error(error),
            Event::Disconnected { .. } => events.emit(json!({"type": "disconnected"})),
        }
    }
}

pub async fn cime(config: Value, events: Events) {
    let tokens = Arc::new(Mutex::new((
        text(&config["accessToken"]),
        text(&config["refreshToken"]),
    )));
    let client_id = text(&config["clientId"]);
    let client_secret = text(&config["clientSecret"]);
    let kinds: Vec<String> = config["events"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(Value::as_str)
        .map(str::to_string)
        .collect();

    let token_state = tokens.clone();
    let token_events = events.clone();
    let Some(connection) = connect(&events, || {
        let (access_token, refresh_token) = token_state
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .clone();
        let token_state = token_state.clone();
        let token_events = token_events.clone();
        cime::Cime::builder(access_token, refresh_token)
            .credentials(&client_id, &client_secret)
            .events(kinds.clone())
            .on_tokens(move |tokens| {
                *token_state.lock().unwrap_or_else(|poisoned| poisoned.into_inner()) =
                    (tokens.access.clone(), tokens.refresh.clone());
                token_events.emit(json!({
                    "type": "token", "accessToken": tokens.access, "refreshToken": tokens.refresh
                }));
            })
            .connect()
    })
    .await
    else {
        return;
    };

    forward(connection, &events, |event| match event {
        cime::CimeEvent::Chat { channel_id, sender_id, nickname, message, time } => json!({
            "type": "chat", "channelId": channel_id, "senderId": sender_id,
            "nickname": nickname, "message": message, "time": time
        }),
        cime::CimeEvent::Donation { channel_id, sender_id, nickname, donation_type, amount, message } => json!({
            "type": "donation", "donationType": donation_type, "channelId": channel_id,
            "senderId": sender_id, "nickname": nickname, "amount": amount, "message": message
        }),
        cime::CimeEvent::Subscription { channel_id, sender_id, nickname, month, tier, tier_name, message } => json!({
            "type": "subscribe", "channelId": channel_id, "senderId": sender_id,
            "nickname": nickname, "month": month, "tier": tier, "tierName": tier_name, "message": message
        }),
        cime::CimeEvent::Drops { channel_id, campaign_id, reward_id, reward_title, count } => json!({
            "type": "drops", "channelId": channel_id, "campaignId": campaign_id,
            "rewardId": reward_id, "rewardTitle": reward_title, "count": count
        }),
        cime::CimeEvent::GoodsPurchase {
            channel_id, sender_id, nickname, message, shop_name, item_name,
            item_count, total_amount, currency
        } => json!({
            "type": "goodsPurchase", "channelId": channel_id, "senderId": sender_id,
            "nickname": nickname, "message": message, "shopName": shop_name,
            "itemName": item_name, "itemCount": item_count,
            "totalAmount": total_amount, "currency": currency
        }),
        cime::CimeEvent::TokensRefreshed(tokens) => json!({
            "type": "token", "accessToken": tokens.access, "refreshToken": tokens.refresh
        }),
    })
    .await;
}

pub async fn soop_live(config: &Value) -> Result<Value, String> {
    let id = text(&config["id"]);
    let info = soop::live_info(&id).await.map_err(|e| format!("channel: {e}"))?;
    Ok(json!({
        "CHDOMAIN": info.chat_domain, "CHATNO": info.chat_no, "FTK": info.ftk,
        "TITLE": info.title, "BJID": info.streamer_id, "BJNICK": info.streamer_nickname,
        "BNO": info.broadcast_no, "CHIP": info.chat_ip, "CHPT": info.chat_port.to_string(),
        "CTIP": info.ct_ip, "CTPT": info.ct_port, "GWIP": info.gw_ip, "GWPT": info.gw_port
    }))
}

pub async fn soop(config: Value, events: Events) {
    let id = text(&config["id"]);
    let balloon = config["balloon"].as_bool().unwrap_or(false);
    let Some(connection) = connect(&events, || soop::Soop::builder(&id).balloon_count(balloon).connect()).await else { return };
    forward(connection, &events, |event| match event {
        soop::SoopEvent::Chat(chat) => json!({
            "type": "chat", "streamer": chat.streamer_id, "id": chat.user.id,
            "nickname": chat.user.nickname, "message": chat.message
        }),
        soop::SoopEvent::Donation(donation) => json!({
            "type": "donation", "streamer": donation.streamer_id, "id": donation.donor.id,
            "nickname": donation.donor.nickname, "amount": donation.amount, "message": donation.message
        }),
    }).await;
}

pub async fn toonation(config: Value, events: Events) {
    let key = text(&config["key"]);
    let Some(connection) = connect(&events, || toonation::Toonation::connect(&key)).await else { return };
    forward(connection, &events, |d| json!({
        "type": "donation", "id": d.id, "nickname": d.nickname,
        "message": d.comment, "amount": d.amount
    })).await;
}

pub async fn weflab(config: Value, events: Events) {
    let key = text(&config["key"]);
    let Some(mut connection) = connect(&events, || weflab::Weflab::connect(&key)).await else { return };
    events.emit(json!({"type": "open"}));
    while let Some(event) = connection.next().await {
        match event {
            Event::Connected { .. } => events.emit(json!({"type": "open"})),
            Event::Error(error) => events.error(error),
            Event::Disconnected { .. } => events.emit(json!({"type": "disconnected"})),
            Event::Message(d) => events.emit(json!({
                "type": "donation", "nickname": d.user.nickname, "uid": d.user.uid,
                "message": d.content, "amount": d.amount, "test": d.is_test, "time": d.timestamp,
                "page": d.source.page, "idx": d.source.idx, "pageid": d.source.page_id,
                "preset": d.source.preset, "platform": d.platform, "donationType": d.donation_type
            })),
        }
    }
}

pub async fn youtube_channel(config: &Value) -> Result<Value, String> {
    let client = youtube::YouTube::new().map_err(|e| e.to_string())?;
    let info = client.channel_info(&text(&config["video"])).await.map_err(|e| e.to_string())?;
    Ok(json!({"name": info.name, "subscribers": info.subscriber_count.map(|n| n.to_string()).unwrap_or_default()}))
}

pub async fn youtube(config: Value, events: Events) {
    let client = match youtube::YouTube::new() {
        Ok(client) => client,
        Err(error) => { events.error(error); return; }
    };
    let video = text(&config["video"]);
    let Some(connection) = connect(&events, || client.connect(&video)).await else { return };
    forward(connection, &events, |event| {
        let (kind, message, content, sticker) = match event {
            youtube::YouTubeEvent::Chat { message, text } => ("chat", message, text, String::new()),
            youtube::YouTubeEvent::SuperChat { message, comment, .. } => ("superchat", message, comment, String::new()),
            youtube::YouTubeEvent::SuperSticker { message, sticker_id, .. } => ("supersticker", message, String::new(), sticker_id),
            youtube::YouTubeEvent::Membership { message, text } => ("membership", message, text, String::new()),
        };
        let details = match kind {
            "superchat" => &message.raw["snippet"]["superChatDetails"],
            "supersticker" => &message.raw["snippet"]["superStickerDetails"],
            _ => &Value::Null,
        };
        let amount = details["amountMicros"].as_str().and_then(|s| s.parse::<f64>().ok())
            .or_else(|| details["amountMicros"].as_f64()).unwrap_or(0.0) / 1_000_000.0;
        json!({
            "type": kind, "author": message.author.name, "authorId": message.author.channel_id,
            "message": content, "sticker": sticker, "amount": amount.to_string(),
            "currency": text(&details["currency"]), "timestamp": text(&message.raw["snippet"]["publishedAt"])
        })
    }).await;
}

pub async fn twitch(config: Value, events: Events) {
    let account = match Account::load(&config).await {
        Ok(account) => account,
        Err(error) => { events.error(error); return; }
    };
    let chat = async {
        if !config["chat"].as_bool().unwrap_or(true) { return; }
        let Some(connection) = connect(&events, || twitch::TwitchChat::connect_as(
            &account.channel_login, &account.login, &account.token
        )).await else { return };
        forward(connection, &events, |chat| {
            let badges: Vec<String> = chat.permissions.iter().map(|p| match p {
                twitch::Permission::Broadcaster => "broadcaster",
                twitch::Permission::Moderator => "moderator",
                twitch::Permission::Vip => "vip",
                twitch::Permission::Subscriber => "subscriber",
                twitch::Permission::Founder => "founder",
                twitch::Permission::Partner => "partner",
                twitch::Permission::PrimeOrTurbo => "premium",
                twitch::Permission::Everyone => "everyone",
            }.to_string()).collect();
            json!({"type": "chat", "id": chat.user_id, "login": chat.login,
                "nickname": chat.display_name, "channel": chat.channel, "message": chat.text, "badges": badges})
        }).await;
    };
    let notifications = async {
        if !config["pubsub"].as_bool().unwrap_or(true) { return; }
        let helix = match twitch::Helix::new(&account.client_id, &account.token) {
            Ok(helix) => helix,
            Err(error) => { events.error(error); return; }
        };
        let kinds = [twitch::SubscriptionKind::Cheer, twitch::SubscriptionKind::Subscribe, twitch::SubscriptionKind::Redemption];
        let Some(connection) = connect(&events, || twitch::TwitchEvents::connect(helix.clone(), &account.channel_id, &kinds)).await else { return };
        forward(connection, &events, |event| match event {
            twitch::TwitchEvent::Cheer { user_id, user_name, bits, message } =>
                json!({"type": "bits", "id": user_id.unwrap_or_default(), "nickname": user_name.unwrap_or_default(), "bits": bits, "message": message}),
            twitch::TwitchEvent::Subscribe { user_id, user_name, tier, is_gift } =>
                json!({"type": "subscribe", "id": user_id, "nickname": user_name, "tier": tier, "gift": is_gift}),
            twitch::TwitchEvent::Redemption { user_id, user_name, reward_title, cost, input, .. } =>
                json!({"type": "redemption", "id": user_id, "nickname": user_name, "title": reward_title, "cost": cost, "input": input}),
            _ => Value::Null,
        }).await;
    };
    tokio::join!(chat, notifications);
}

/// Resolves the socket payload of an alert box key.
pub async fn toonation_payload(config: &Value) -> Result<Value, String> {
    let key = config["key"].as_str().ok_or("config: key missing")?;
    let page = net::http()?
        .get(format!("https://toon.at/widget/alertbox/{key}"))
        .send()
        .await
        .map_err(|error| format!("http: {}", error.without_url()))?
        .text()
        .await
        .map_err(|error| format!("http: {}", error.without_url()))?;
    let pattern = regex::Regex::new(r#"\\u0022payload\\u0022:\\u0022(.*?)\\u0022,"#).map_err(|error| error.to_string())?;
    let found = pattern.captures(&page).ok_or("token: payload not found")?;
    Ok(Value::String(found[1].to_string()))
}

/// Reads the creator name from the rendered donate page using a local Chrome.
pub async fn toonation_streamer(config: &Value) -> Result<Value, String> {
    let id = config["id"].as_str().ok_or("config: id missing")?;
    if !id.chars().all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-') {
        return Err("config: invalid id".to_string());
    }
    let candidates = [
        std::env::var("CHROME_PATH").unwrap_or_default(),
        "google-chrome".into(),
        "google-chrome-stable".into(),
        "chromium".into(),
        "chromium-browser".into(),
        r"C:\Program Files\Google\Chrome\Application\chrome.exe".into(),
        "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome".into(),
    ];
    for binary in candidates.iter().filter(|binary| !binary.is_empty()) {
        let mut command = tokio::process::Command::new(binary);
        command
            .args(["--headless", "--disable-gpu", "--virtual-time-budget=5000", "--dump-dom"])
            .arg(format!("https://toon.at/donate/{id}"))
            .kill_on_drop(true);
        let Ok(result) = tokio::time::timeout(Duration::from_secs(20), command.output()).await else {
            return Err("chrome: timed out".to_string());
        };
        let Ok(output) = result else { continue };
        let dom = String::from_utf8_lossy(&output.stdout);
        let pattern = regex::Regex::new(r#"class="[^"]*DisplayCreatorName[^"]*"[^>]*>(?:\s*<[^>]+>)*\s*([^<]+)"#)
            .map_err(|error| error.to_string())?;
        let found = pattern.captures(&dom).ok_or("streamer: name not found")?;
        let name = found[1].trim().replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
        return Ok(Value::String(name));
    }
    Err("chrome: executable not found, set CHROME_PATH".to_string())
}

/// Reads the login data embedded in a Weflab page.
pub async fn weflab_login(config: &Value) -> Result<Value, String> {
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
pub async fn youtube_prepare(config: &Value) -> Result<Value, String> {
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
