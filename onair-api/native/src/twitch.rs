use crate::net::{self, number, text, Events, Protocol, Timing};
use serde_json::{json, Value};
use std::time::Duration;

const HELIX: &str = "https://api.twitch.tv/helix";
const EVENTSUB: &str = "wss://eventsub.wss.twitch.tv/ws";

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
pub async fn info(config: &Value) -> Result<Value, String> {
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

/// Reads one IRCv3 tag.
fn tag<'a>(tags: &'a str, name: &str) -> &'a str {
    tags.split(';').filter_map(|pair| pair.split_once('=')).find(|(key, _)| *key == name).map_or("", |(_, value)| value)
}

struct Irc {
    events: Events,
    account: Account,
    leave: bool,
}

impl Protocol for Irc {
    fn on_open(&mut self) -> Vec<String> {
        vec![
            "CAP REQ :twitch.tv/tags twitch.tv/commands".to_string(),
            format!("PASS oauth:{}", self.account.token),
            format!("NICK {}", self.account.login),
            format!("JOIN #{}", self.account.channel_login),
        ]
    }

    fn on_text(&mut self, raw: &str) -> Vec<String> {
        let mut replies = Vec::new();
        for line in raw.split("\r\n").filter(|line| !line.is_empty()) {
            if let Some(token) = line.strip_prefix("PING ") {
                replies.push(format!("PONG {token}"));
                continue;
            }
            let (tags, rest) = match line.strip_prefix('@').and_then(|line| line.split_once(' ')) {
                Some(split) => split,
                None => ("", line),
            };
            let mut words = rest.splitn(4, ' ');
            let source = words.next().unwrap_or("");
            let command = words.next().unwrap_or("");
            if command == "RECONNECT" {
                self.leave = true;
                continue;
            }
            if command == "NOTICE" && rest.contains("authentication failed") {
                self.events.error("chat authentication failed");
                continue;
            }
            if command != "PRIVMSG" {
                continue;
            }
            let channel = words.next().unwrap_or("").trim_start_matches('#');
            let message = words.next().unwrap_or("");
            let message = message.strip_prefix(':').unwrap_or(message);
            let login = source.trim_start_matches(':').split('!').next().unwrap_or("");
            let badges: Vec<&str> = tag(tags, "badges").split(',').filter_map(|badge| badge.split('/').next()).filter(|badge| !badge.is_empty()).collect();
            self.events.emit(json!({
                "type": "chat", "id": tag(tags, "user-id"), "login": login,
                "nickname": tag(tags, "display-name"), "channel": channel,
                "message": message, "badges": badges
            }));
        }
        replies
    }

    fn should_leave(&mut self) -> bool {
        self.leave
    }
}

/// Creates the EventSub subscriptions of a session.
async fn subscribe(account: Account, session: String, events: Events) {
    let condition = json!({ "broadcaster_user_id": account.channel_id });
    for kind in ["channel.cheer", "channel.subscribe", "channel.channel_points_custom_reward_redemption.add"] {
        let body = json!({
            "type": kind, "version": "1", "condition": condition,
            "transport": { "method": "websocket", "session_id": session }
        });
        let Ok(client) = net::http() else { return };
        let request = account.sign(client.post(format!("{HELIX}/eventsub/subscriptions")))
            .header("Content-Type", "application/json")
            .body(body.to_string());
        if let Err(message) = net::fetch_json(request).await {
            events.error(format!("{kind}: {message}"));
        }
    }
}

struct EventSub {
    events: Events,
    account: Account,
    resumed: bool,
    next: Option<String>,
    leave: bool,
}

impl Protocol for EventSub {
    fn on_text(&mut self, raw: &str) -> Vec<String> {
        let Ok(body) = serde_json::from_str::<Value>(raw) else { return Vec::new() };
        let payload = &body["payload"];
        match body["metadata"]["message_type"].as_str() {
            Some("session_welcome") if !self.resumed => {
                tokio::spawn(subscribe(self.account.clone(), text(&payload["session"]["id"]), self.events.clone()));
            }
            Some("session_reconnect") => {
                self.next = payload["session"]["reconnect_url"].as_str().map(str::to_string);
                self.leave = true;
            }
            Some("revocation") => self.events.error("eventsub subscription revoked"),
            Some("notification") => {
                let event = &payload["event"];
                let user = text(&event["user_id"]);
                let name = text(&event["user_name"]);
                match payload["subscription"]["type"].as_str() {
                    Some("channel.cheer") => self.events.emit(json!({
                        "type": "bits", "id": user, "nickname": name,
                        "bits": number(&event["bits"]), "message": text(&event["message"])
                    })),
                    Some("channel.subscribe") => self.events.emit(json!({
                        "type": "subscribe", "id": user, "nickname": name,
                        "tier": text(&event["tier"]), "gift": event["is_gift"].as_bool().unwrap_or(false)
                    })),
                    _ => self.events.emit(json!({
                        "type": "redemption", "id": user, "nickname": name,
                        "title": text(&event["reward"]["title"]), "cost": number(&event["reward"]["cost"]),
                        "input": text(&event["user_input"])
                    })),
                }
            }
            _ => {}
        }
        Vec::new()
    }

    fn should_leave(&mut self) -> bool {
        self.leave
    }
}

/// Runs the chat and EventSub connections of one channel.
pub async fn run(config: Value, events: Events) {
    let chat = async {
        if !config["chat"].as_bool().unwrap_or(true) {
            return std::future::pending::<()>().await;
        }
        let timing = Timing {
            idle: Duration::from_secs(150),
            ping_frame: None,
            ping_text: Some((Duration::from_secs(60), "PING :tmi.twitch.tv".to_string())),
            max_age: None,
        };
        net::supervise(events.clone(), || async {
            let mut irc = Irc { events: events.clone(), account: Account::load(&config).await?, leave: false };
            net::socket("wss://irc-ws.chat.twitch.tv:443", &timing, &events, &mut irc).await
        })
        .await
    };
    let notifications = async {
        if !config["pubsub"].as_bool().unwrap_or(true) {
            return std::future::pending::<()>().await;
        }
        let timing = Timing { idle: Duration::from_secs(45), ping_frame: None, ping_text: None, max_age: None };
        let resume = std::sync::Mutex::new(None::<String>);
        net::supervise(events.clone(), || async {
            let account = Account::load(&config).await?;
            let mut url = resume.lock().ok().and_then(|mut slot| slot.take());
            loop {
                let resumed = url.is_some();
                let mut sub = EventSub { events: events.clone(), account: account.clone(), resumed, next: None, leave: false };
                net::socket(url.as_deref().unwrap_or(EVENTSUB), &timing, &events, &mut sub).await?;
                if sub.next.is_none() {
                    return Ok(());
                }
                url = sub.next;
            }
        })
        .await
    };
    tokio::join!(chat, notifications);
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::tests::{sink, wait_for};

    #[test]
    fn parses_chat_and_answers_ping() {
        let (events, receiver) = sink();
        let account = Account { token: "t".into(), client_id: "c".into(), login: "me".into(), channel_id: "1".into(), channel_login: "ch".into() };
        let mut irc = Irc { events, account, leave: false };
        let replies = irc.on_text("PING :x\r\n@badges=subscriber/1;display-name=닉;user-id=7 :a!a@a PRIVMSG #ch :안녕 🎉 :)\r\n");
        assert_eq!(replies, vec!["PONG :x"]);
        let chat = wait_for(&receiver, "chat");
        assert_eq!(chat["message"], "안녕 🎉 :)");
        assert_eq!(chat["badges"][0], "subscriber");
        irc.on_text(":tmi.twitch.tv RECONNECT\r\n");
        assert!(irc.should_leave());
    }
}
