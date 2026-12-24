use crate::net::{self, Events};
use crate::streaming::{connect, forward, price, rejected, youtube_event};
use serde_json::{json, Value};
use std::convert::Infallible;
use std::ffi::{CStr, CString};
use std::sync::atomic::{AtomicU32, Ordering};
use std::sync::mpsc::{channel, Receiver};
use streaming_rs::youtube::{Author, Message, YouTubeEvent};
use streaming_rs::{Connection, Error, Event};

/// Creates an event sink and its reader.
fn sink() -> (Events, Receiver<String>) {
    let (sender, receiver) = channel();
    (Events(sender), receiver)
}

/// Drains the queued events.
fn drain(receiver: &Receiver<String>) -> Vec<Value> {
    receiver.try_iter().map(|raw| serde_json::from_str(&raw).unwrap()).collect()
}

fn kinds(events: &[Value]) -> Vec<&str> {
    events.iter().map(|event| event["type"].as_str().unwrap()).collect()
}

#[test]
fn reads_displayed_prices() {
    assert_eq!(price("₩1,000"), (1000.0, "₩".to_string()));
    assert_eq!(price("$5.00"), (5.0, "$".to_string()));
    assert_eq!(price("CA$2.50"), (2.5, "CA$".to_string()));
    assert_eq!(price("SGD 1,234.56"), (1234.56, "SGD".to_string()));
    assert_eq!(price(""), (0.0, String::new()));
}

#[test]
fn super_chat_keeps_its_amount() {
    let message = Message {
        id: "1".into(),
        author: Author { name: "닉".into(), channel_id: "c".into() },
        published_at: None,
        video_id: "v".into(),
        raw: json!({}),
    };
    let chat = youtube_event(YouTubeEvent::SuperChat { message: message.clone(), amount: "₩10,000".into(), comment: "응원".into() });
    assert_eq!((chat["type"].as_str(), chat["amount"].as_str()), (Some("superchat"), Some("10000")));
    assert_eq!(chat["message"], "응원");
    let sticker = youtube_event(YouTubeEvent::SuperSticker { message, amount: "$2.00".into(), sticker_id: "s".into() });
    assert_eq!((sticker["amount"].as_str(), sticker["currency"].as_str()), (Some("2"), Some("$")));
}

#[test]
fn only_permanent_twitch_errors_stop_retrying() {
    assert!(rejected("status401: {}"));
    assert!(rejected("channel: not found"));
    assert!(rejected("config: token or channel missing"));
    assert!(!rejected("http: timed out"));
    assert!(!rejected("status503: {}"));
}

#[tokio::test(start_paused = true)]
async fn connect_retries_until_a_fatal_error() {
    let (events, receiver) = sink();
    let attempts = AtomicU32::new(0);
    let result: Option<()> = connect(&events, || {
        let attempt = attempts.fetch_add(1, Ordering::Relaxed);
        async move {
            Err(if attempt < 2 { Error::Unavailable("later".into()) } else { Error::InvalidArgument("never".into()) })
        }
    })
    .await;
    assert!(result.is_none());
    assert_eq!(attempts.load(Ordering::Relaxed), 3);
    assert_eq!(kinds(&drain(&receiver)), ["error", "disconnected", "error", "disconnected", "error", "disconnected"]);
}

#[tokio::test]
async fn forwards_one_open_and_skips_unmapped_messages() {
    let (events, receiver) = sink();
    let connection = Connection::<u8, Infallible>::spawn(|mut context| async move {
        context.ready();
        context.emit(Event::Connected { reconnect: false });
        context.emit(Event::Message(0));
        context.emit(Event::Message(7));
    })
    .await
    .unwrap();
    forward(connection, &events, |n| if n == 0 { Value::Null } else { json!({ "type": "chat", "n": n }) }).await;
    let received = drain(&receiver);
    assert_eq!(kinds(&received), ["open", "chat"]);
    assert_eq!(received[1]["n"], 7);
}

#[test]
fn extracts_the_body_of_an_http_error() {
    assert_eq!(net::error_body("status403: {\"a\":1}"), json!({ "a": 1 }));
    assert_eq!(net::error_body("http: timed out"), Value::Null);
}

/// Reads and releases a string returned through the C ABI.
unsafe fn take(pointer: *mut std::ffi::c_char) -> Option<String> {
    if pointer.is_null() {
        return None;
    }
    let value = CStr::from_ptr(pointer).to_str().unwrap().to_string();
    crate::oa_free(pointer);
    Some(value)
}

#[test]
fn abi_lifecycle_with_concurrent_poll_close_and_shutdown() {
    let config = CString::new(r#"{"kind":"twitch"}"#).unwrap();
    unsafe {
        assert_eq!(crate::oa_open(std::ptr::null()), 0);
        for _ in 0..3 {
            let ids: Vec<u64> = (0..8).map(|_| crate::oa_open(config.as_ptr())).collect();
            assert!(ids.iter().all(|id| *id != 0));
            let pollers: Vec<_> = ids
                .iter()
                .map(|&id| {
                    std::thread::spawn(move || loop {
                        if take(crate::oa_poll(id, 20)).is_some_and(|event| event.contains("\"closed\"")) {
                            return;
                        }
                    })
                })
                .collect();
            ids.iter().for_each(|&id| crate::oa_close(id));
            ids.iter().for_each(|&id| crate::oa_close(id));
            pollers.into_iter().for_each(|poller| poller.join().unwrap());
            assert!(take(crate::oa_poll(ids[0], 1)).unwrap().contains("closed"));
            crate::oa_shutdown();
        }
        let bad = CString::new(r#"{"kind":"nope"}"#).unwrap();
        assert!(take(crate::oa_call(bad.as_ptr())).unwrap().contains("unknown request"));
        crate::oa_shutdown();
    }
}
