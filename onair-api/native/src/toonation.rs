use crate::net::{self, text};
use serde_json::Value;
use std::time::Duration;

/// Resolves the socket payload of an alert box key.
pub async fn payload(config: &Value) -> Result<Value, String> {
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
pub async fn streamer(config: &Value) -> Result<Value, String> {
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

