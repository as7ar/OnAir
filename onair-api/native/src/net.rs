use serde_json::{json, Value};
use std::sync::mpsc::Sender;
use std::time::Duration;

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
