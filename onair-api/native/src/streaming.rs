use crate::net::{self, number, text, Events};
use serde_json::{json, Value};
use streaming_rs::{Connection, Event};
use streaming_rs::{soop, toonation, weflab, twitch, youtube};
use std::future::Future;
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
    let client = youtube::YouTube::new(text(&config["key"])).map_err(|e| e.to_string())?;
    let info = client.channel_info(&text(&config["video"])).await.map_err(|e| e.to_string())?;
    Ok(json!({"name": info.name, "subscribers": info.subscriber_count.map(|n| n.to_string()).unwrap_or_default()}))
}

pub async fn youtube(config: Value, events: Events) {
    let client = match youtube::YouTube::new(text(&config["key"])) {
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
        };
        let details = if kind == "superchat" { &message.raw["snippet"]["superChatDetails"] }
            else { &message.raw["snippet"]["superStickerDetails"] };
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
