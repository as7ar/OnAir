use futures_util::{SinkExt, StreamExt};
use serde_json::{json, Value};
use std::future::Future;
use std::sync::mpsc::Sender;
use std::time::{Duration, Instant};
use tokio::time::{interval_at, sleep, timeout};
use tokio_tungstenite::{connect_async, tungstenite::Message};

/// Event sink read by the JVM.
#[derive(Clone)]
pub struct Events(pub Sender<String>);

impl Events {
    /// Queues one event.
    pub fn emit(&self, value: Value) {
        let _ = self.0.send(value.to_string());
    }

    /// Queues an error event.
    pub fn error(&self, message: impl ToString) {
        self.emit(json!({ "type": "error", "message": message.to_string() }));
    }
}

/// Timing rules of one socket.
pub struct Timing {
    pub idle: Duration,
    pub ping_frame: Option<Duration>,
    pub ping_text: Option<(Duration, String)>,
    pub max_age: Option<Duration>,
}

/// Message handling of one socket. `on_text` returns replies.
pub trait Protocol: Send {
    fn on_open(&mut self) -> Vec<String> {
        Vec::new()
    }
    fn on_text(&mut self, text: &str) -> Vec<String>;
    fn on_tick(&mut self) {}
    fn should_leave(&mut self) -> bool {
        false
    }
}

/// Builds an HTTP client with a browser user agent.
pub fn http() -> Result<reqwest::Client, String> {
    reqwest::Client::builder()
        .user_agent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
        .timeout(Duration::from_secs(20))
        .build()
        .map_err(|error| format!("http: {error}"))
}

/// Sends a request and returns the JSON body of a successful response.
pub async fn fetch_json(request: reqwest::RequestBuilder) -> Result<Value, String> {
    let response = request.send().await.map_err(|error| format!("http: {}", error.without_url()))?;
    let status = response.status();
    let text = response.text().await.map_err(|error| format!("http: {}", error.without_url()))?;
    if !status.is_success() {
        return Err(format!("status{}: {text}", status.as_u16()));
    }
    if text.is_empty() {
        return Ok(Value::Null);
    }
    serde_json::from_str(&text).map_err(|error| format!("json: {error}"))
}

/// Parses the body of an HTTP error produced by `fetch_json`.
pub fn error_body(error: &str) -> Value {
    error.split_once(": ").and_then(|(_, body)| serde_json::from_str(body).ok()).unwrap_or(Value::Null)
}

/// Reads a string or number field as a string.
pub fn text(value: &Value) -> String {
    match value {
        Value::String(text) => text.clone(),
        Value::Null => String::new(),
        other => other.to_string(),
    }
}

/// Reads a number that may be encoded as a string.
pub fn number(value: &Value) -> i64 {
    value.as_i64().or_else(|| value.as_str().and_then(|text| text.parse().ok())).unwrap_or(0)
}

/// Runs one connection until it closes, goes silent or expires.
pub async fn socket(url: &str, timing: &Timing, events: &Events, protocol: &mut impl Protocol) -> Result<(), String> {
    let (stream, _) = timeout(Duration::from_secs(15), connect_async(url))
        .await
        .map_err(|_| "connect timed out".to_string())?
        .map_err(|error| format!("connect failed: {error}"))?;
    let (mut writer, mut reader) = stream.split();
    events.emit(json!({ "type": "open" }));
    for reply in protocol.on_open() {
        writer.send(Message::text(reply)).await.map_err(|error| error.to_string())?;
    }

    let started = Instant::now();
    let mut received = Instant::now();
    let second = Duration::from_secs(1);
    let mut tick = interval_at(tokio::time::Instant::now() + second, second);
    let mut framed = Instant::now();
    let mut texted = Instant::now();

    loop {
        tokio::select! {
            message = reader.next() => {
                let Some(message) = message else { return Ok(()) };
                let message = message.map_err(|error| error.to_string())?;
                received = Instant::now();
                let replies = match message {
                    Message::Text(body) => protocol.on_text(&body),
                    Message::Binary(body) => protocol.on_text(&String::from_utf8_lossy(&body)),
                    Message::Close(frame) => return Err(format!("closed by server: {frame:?}")),
                    _ => Vec::new(),
                };
                for reply in replies {
                    writer.send(Message::text(reply)).await.map_err(|error| error.to_string())?;
                }
                if protocol.should_leave() {
                    return Ok(());
                }
            }
            _ = tick.tick() => {
                protocol.on_tick();
                if protocol.should_leave() {
                    return Ok(());
                }
                if received.elapsed() > timing.idle {
                    return Err("connection went silent".to_string());
                }
                if timing.max_age.is_some_and(|age| started.elapsed() > age) {
                    return Ok(());
                }
                if timing.ping_frame.is_some_and(|every| framed.elapsed() >= every) {
                    framed = Instant::now();
                    writer.send(Message::Ping(Default::default())).await.map_err(|error| error.to_string())?;
                }
                if let Some((every, body)) = &timing.ping_text {
                    if texted.elapsed() >= *every {
                        texted = Instant::now();
                        writer.send(Message::text(body.clone())).await.map_err(|error| error.to_string())?;
                    }
                }
            }
        }
    }
}

/// Repeats a connection forever with exponential backoff.
pub async fn supervise<F, Fut>(events: Events, mut attempt: F)
where
    F: FnMut() -> Fut,
    Fut: Future<Output = Result<(), String>>,
{
    let mut delay = 1;
    loop {
        let started = Instant::now();
        let result = attempt().await;
        if let Err(message) = &result {
            events.error(message);
        }
        events.emit(json!({ "type": "disconnected" }));
        if started.elapsed() > Duration::from_secs(60) {
            delay = 1;
        }
        sleep(Duration::from_secs(delay)).await;
        delay = (delay * 2).min(60);
    }
}
