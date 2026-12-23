use crate::net::{self, text, Events, Protocol, Timing};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::time::{Duration, Instant};

const SEPARATOR: char = '\u{c}';
const PREFIX: &str = "\u{1b}\t";

/// Frames one SOOP chat packet.
fn packet(command: &str, data: &str) -> String {
    format!("{PREFIX}{command}{:06}00{data}", data.len())
}

/// Fetches the live broadcast information of a streamer.
pub async fn live(config: &Value) -> Result<Value, String> {
    let id = config["id"].as_str().ok_or("config: id missing")?;
    let request = net::http()?
        .post("https://live.sooplive.co.kr/afreeca/player_live_api.php")
        .query(&[("bjid", id)])
        .form(&[
            ("bid", id),
            ("type", "live"),
            ("pwd", ""),
            ("player_type", "html5"),
            ("stream_type", "common"),
            ("quality", "HD"),
            ("mode", "landing"),
            ("is_revive", "false"),
            ("from_api", "0"),
        ]);
    let body = net::fetch_json(request).await?;
    let channel = &body["CHANNEL"];
    if !channel.is_object() {
        return Err("channel: missing".to_string());
    }
    if text(&channel["CHDOMAIN"]).is_empty() {
        return Err("offline: channel is not live".to_string());
    }
    let mut info = serde_json::Map::new();
    for key in ["CHDOMAIN", "CHATNO", "FTK", "TITLE", "BJID", "BJNICK", "BNO", "CHIP", "CHPT", "CTIP", "CTPT", "GWIP", "GWPT"] {
        info.insert(key.to_string(), Value::String(text(&channel[key])));
    }
    let port: u32 = text(&channel["CHPT"]).parse().map_err(|_| "json: invalid port")?;
    info.insert("CHPT".to_string(), Value::String((port + 1).to_string()));
    Ok(Value::Object(info))
}

/// Balloon packet waiting for its chat message.
struct Pending {
    user: String,
    amount: i64,
    at: Instant,
}

struct Chat {
    events: Events,
    streamer: String,
    room: String,
    balloon: bool,
    pending: HashMap<String, Vec<Pending>>,
}

impl Chat {
    /// Emits a donation event.
    fn donate(&self, user: &str, nickname: &str, amount: i64, message: &str) {
        self.events.emit(json!({
            "type": "donation", "streamer": self.streamer, "id": user,
            "nickname": nickname, "amount": amount, "message": message
        }));
    }
}

impl Protocol for Chat {
    fn on_open(&mut self) -> Vec<String> {
        vec![packet("0001", "\u{c}\u{c}\u{c}16\u{c}")]
    }

    fn on_text(&mut self, raw: &str) -> Vec<String> {
        let cleaned = raw.replace(PREFIX, "");
        let parts: Vec<&str> = cleaned.split(SEPARATOR).collect();
        let Some(command) = parts.first().and_then(|head| head.get(..4)) else { return Vec::new() };
        let data = &parts[1..];
        let field = |index: usize| data.get(index).copied().unwrap_or("");

        if command == "0001" {
            let join = format!("\u{c}{}{}", self.room, "\u{c}".repeat(5));
            return vec![packet("0002", &join)];
        }
        if command == "0018" {
            let Ok(count) = field(3).parse::<i64>() else { return Vec::new() };
            let amount = if self.balloon { count } else { count * 100 };
            let entry = Pending { user: field(1).to_string(), amount, at: Instant::now() };
            self.pending.entry(field(2).to_string()).or_default().push(entry);
            return Vec::new();
        }
        if command != "0005" {
            return Vec::new();
        }

        let (message, user, nickname) = (field(0), field(1), field(5));
        let donation = self.pending.get_mut(nickname).and_then(|queue| (!queue.is_empty()).then(|| queue.remove(0)));
        if let Some(donation) = donation {
            self.donate(&donation.user, nickname, donation.amount, message);
            return Vec::new();
        }
        self.events.emit(json!({
            "type": "chat", "streamer": self.streamer, "id": user,
            "nickname": nickname, "message": message
        }));
        Vec::new()
    }

    fn on_tick(&mut self) {
        let mut expired = Vec::new();
        for (nickname, queue) in self.pending.iter_mut() {
            while queue.first().is_some_and(|entry| entry.at.elapsed() >= Duration::from_secs(1)) {
                expired.push((nickname.clone(), queue.remove(0)));
            }
        }
        self.pending.retain(|_, queue| !queue.is_empty());
        for (nickname, donation) in expired {
            self.donate(&donation.user, &nickname, donation.amount, "");
        }
    }
}

impl Drop for Chat {
    fn drop(&mut self) {
        for (nickname, queue) in std::mem::take(&mut self.pending) {
            for donation in queue {
                self.donate(&donation.user, &nickname, donation.amount, "");
            }
        }
    }
}

/// Keeps a SOOP chat connection, refreshing broadcast data on every attempt.
pub async fn run(config: Value, events: Events) {
    let timing = Timing {
        idle: Duration::from_secs(300),
        ping_frame: None,
        ping_text: Some((Duration::from_secs(60), packet("0000", "\u{c}"))),
        max_age: None,
    };
    net::supervise(events.clone(), || async {
        let info = live(&config).await?;
        let url = format!(
            "wss://{}:{}/Websocket/{}",
            text(&info["CHDOMAIN"]), text(&info["CHPT"]), text(&info["BJID"])
        );
        let mut chat = Chat {
            events: events.clone(),
            streamer: text(&info["BJID"]),
            room: text(&info["CHATNO"]),
            balloon: config["balloon"].as_bool().unwrap_or(false),
            pending: HashMap::new(),
        };
        net::socket(&url, &timing, &events, &mut chat).await
    })
    .await
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::tests::{sink, wait_for};

    fn chat(events: Events) -> Chat {
        Chat { events, streamer: "bj".into(), room: "1".into(), balloon: false, pending: HashMap::new() }
    }

    fn donation(count: u32) -> String {
        packet("0018", &format!("\u{c}bj\u{c}uid\u{c}닉\u{c}{count}\u{c}"))
    }

    #[test]
    fn length_counts_bytes() {
        assert_eq!(packet("0005", "한🎉"), "\u{1b}\t000500000700한🎉");
    }

    #[test]
    fn pairs_each_donation_once_with_unicode_chat() {
        let (events, receiver) = sink();
        let mut chat = chat(events);
        chat.on_text(&donation(5));
        chat.on_text(&donation(7));
        let message = packet("0005", "\u{c}안녕 🎉\u{c}uid\u{c}0\u{c}0\u{c}0\u{c}닉\u{c}");
        chat.on_text(&message);
        chat.on_text(&message);
        chat.on_text(&message);
        let first = wait_for(&receiver, "donation");
        assert_eq!((first["amount"].as_i64(), first["message"].as_str()), (Some(500), Some("안녕 🎉")));
        assert_eq!(wait_for(&receiver, "donation")["amount"], 700);
        assert_eq!(wait_for(&receiver, "chat")["message"], "안녕 🎉");
    }

    #[test]
    fn pending_donation_survives_disconnect() {
        let (events, receiver) = sink();
        let mut connection = chat(events);
        connection.on_text(&donation(3));
        drop(connection);
        assert_eq!(wait_for(&receiver, "donation")["amount"], 300);
    }

    #[test]
    fn ignores_malformed_packets() {
        let (events, receiver) = sink();
        let mut chat = chat(events);
        for raw in ["", "1", "한글", "\u{1b}\t0018", "\u{1b}\t000500000000"] {
            chat.on_text(raw);
        }
        drop(chat);
        assert!(receiver.try_iter().all(|event| event.contains("\"chat\"")));
    }
}
