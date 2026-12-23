use crate::net::{self, number, text, Events, Protocol, Timing};
use serde_json::{json, Value};
use std::time::Duration;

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

struct Page {
    events: Events,
    idx: String,
}

impl Protocol for Page {
    fn on_text(&mut self, raw: &str) -> Vec<String> {
        // text: 40{\"sid\":\"RKvSWkbKA8timc0JCl4G\"}
        // text
        if raw == "2" {
            return vec!["3".to_string()];
        }
        if raw.starts_with('0') {
            return vec!["40".to_string()];
        }
        if raw.starts_with("40") {
            let join = json!(["msg", { "type": "join", "page": "page", "idx": self.idx, "pageid": "chat", "preset": "0" }]);
            return vec![format!("42{join}")];
        }
        let Some(body) = raw.strip_prefix("42") else { return Vec::new() };
        let Ok(frame) = serde_json::from_str::<Value>(body) else { return Vec::new() };
        let received = &frame[1];
        let data = &received["data"];
        if frame[0] != "msg" || data["value"].is_null() || data["uname"].is_null() {
            return Vec::new();
        }
        self.events.emit(json!({
            "type": "donation",
            "nickname": text(&data["uname"]),
            "uid": text(&data["uid"]),
            "message": text(&data["msg"]),
            "amount": number(&data["value"]),
            "test": received["type"] == "test_donation", // test_donation
            "time": number(&data["time"]),
            "page": text(&received["page"]),
            "idx": text(&received["idx"]),
            "pageid": text(&received["pageid"]),
            "preset": text(&received["preset"]),
            "platform": text(&data["platform"]),
            "donationType": text(&data["type"])
        }));
        Vec::new()
    }
}

/// Keeps a Weflab socket.io connection.
pub async fn run(config: Value, events: Events) {
    let timing = Timing { idle: Duration::from_secs(90), ping_frame: None, ping_text: None, max_age: None };
    net::supervise(events.clone(), || async {
        let data = login(&config).await?;
        let idx = text(&data["idx"]);
        let url = format!("wss://ssmain.weflab.com/socket.io/?idx={idx}&type=page&page=chat&EIO=4&transport=websocket");
        net::socket(&url, &timing, &events, &mut Page { events: events.clone(), idx }).await
    })
    .await
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::tests::{sink, wait_for};

    #[test]
    fn performs_handshake_and_parses_donation() {
        let (events, receiver) = sink();
        let mut page = Page { events, idx: "9".into() };
        assert_eq!(page.on_text("0{}"), vec!["40"]);
        assert!(page.on_text("40{\"sid\":\"x\"}")[0].contains("\"idx\":\"9\""));
        assert_eq!(page.on_text("2"), vec!["3"]);
        page.on_text(r#"42["msg",{"type":"test_donation","idx":"9","data":{"uname":"닉","value":"100","msg":"🎉"}}]"#);
        let donation = wait_for(&receiver, "donation");
        assert_eq!((donation["amount"].as_i64(), donation["test"].as_bool()), (Some(100), Some(true)));
    }
}
