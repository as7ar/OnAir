use crate::net::{self, Events, Protocol, Timing};
use futures_util::{SinkExt, StreamExt};
use serde_json::{json, Value};
use std::ffi::{CStr, CString};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{channel, Receiver};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::net::TcpListener;
use tokio_tungstenite::tungstenite::Message;

/// Creates an event sink and its reader.
pub fn sink() -> (Events, Receiver<String>) {
    let (sender, receiver) = channel();
    (Events(sender), receiver)
}

/// Waits for the next event of one type.
pub fn wait_for(receiver: &Receiver<String>, kind: &str) -> Value {
    let deadline = Instant::now() + Duration::from_secs(10);
    while Instant::now() < deadline {
        let Ok(raw) = receiver.recv_timeout(Duration::from_millis(100)) else { continue };
        let value: Value = serde_json::from_str(&raw).unwrap();
        if value["type"] == kind {
            return value;
        }
    }
    panic!("no {kind} event");
}

struct Echo(Events);

impl Protocol for Echo {
    fn on_text(&mut self, text: &str) -> Vec<String> {
        self.0.emit(json!({ "type": "text", "value": text }));
        Vec::new()
    }
}

fn timing(idle: u64) -> Timing {
    Timing { idle: Duration::from_secs(idle), ping_frame: None, ping_text: None, max_age: None }
}

#[tokio::test(flavor = "multi_thread")]
async fn reconnects_after_server_closes_and_keeps_unicode() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("ws://{}", listener.local_addr().unwrap());
    tokio::spawn(async move {
        for round in 0..2 {
            let (stream, _) = listener.accept().await.unwrap();
            let mut socket = tokio_tungstenite::accept_async(stream).await.unwrap();
            socket.send(Message::text(format!("한글 🎉 {round}"))).await.unwrap();
            socket.close(None).await.unwrap();
            while socket.next().await.is_some() {}
        }
    });
    let (events, receiver) = sink();
    let task = tokio::spawn(async move {
        net::supervise(events.clone(), || async {
            net::socket(&url, &timing(5), &events, &mut Echo(events.clone())).await
        })
        .await
    });
    tokio::task::spawn_blocking(move || {
        assert_eq!(wait_for(&receiver, "text")["value"], "한글 🎉 0");
        assert_eq!(wait_for(&receiver, "text")["value"], "한글 🎉 1");
    })
    .await
    .unwrap();
    task.abort();
}

#[tokio::test]
async fn silent_connection_is_dropped() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("ws://{}", listener.local_addr().unwrap());
    tokio::spawn(async move {
        let (stream, _) = listener.accept().await.unwrap();
        let _socket = tokio_tungstenite::accept_async(stream).await.unwrap();
        tokio::time::sleep(Duration::from_secs(30)).await;
    });
    let (events, _receiver) = sink();
    let result = net::socket(&url, &timing(1), &events, &mut Echo(events.clone())).await;
    assert_eq!(result.unwrap_err(), "connection went silent");
}

#[tokio::test]
async fn refused_connection_is_an_error() {
    let (events, _receiver) = sink();
    let result = net::socket("ws://127.0.0.1:1", &timing(1), &events, &mut Echo(events.clone())).await;
    assert!(result.unwrap_err().starts_with("connect failed"));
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

struct LeaveOnTick(Arc<AtomicBool>);

impl Protocol for LeaveOnTick {
    fn on_text(&mut self, _text: &str) -> Vec<String> {
        Vec::new()
    }

    fn should_leave(&mut self) -> bool {
        self.0.load(Ordering::Relaxed)
    }
}

#[tokio::test]
async fn protocol_can_leave_without_incoming_frames() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("ws://{}", listener.local_addr().unwrap());
    tokio::spawn(async move {
        let (stream, _) = listener.accept().await.unwrap();
        let _socket = tokio_tungstenite::accept_async(stream).await.unwrap();
        tokio::time::sleep(Duration::from_secs(3)).await;
    });

    let leave = Arc::new(AtomicBool::new(false));
    let signal = leave.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(100)).await;
        signal.store(true, Ordering::Relaxed);
    });

    let (events, _receiver) = sink();
    let result = net::socket(&url, &timing(5), &events, &mut LeaveOnTick(leave)).await;
    assert!(result.is_ok());
}
