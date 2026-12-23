mod cime;
mod net;
mod streaming;

#[cfg(test)]
mod tests;

use serde_json::{json, Value};
use std::collections::HashMap;
use std::ffi::{c_char, CStr, CString};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::mpsc::{channel, Receiver, RecvTimeoutError};
use std::sync::{Arc, LazyLock, Mutex, MutexGuard};
use std::time::Duration;
use tokio::runtime::{Handle, Runtime};
use tokio::task::AbortHandle;

struct Session {
    events: Arc<Mutex<Receiver<String>>>,
    task: AbortHandle,
}

/// Removes a session whose event channel is finished.
fn forget(id: u64) {
    lock(&SESSIONS).remove(&id);
}

static RUNTIME: Mutex<Option<Runtime>> = Mutex::new(None);
static SESSIONS: LazyLock<Mutex<HashMap<u64, Session>>> = LazyLock::new(Default::default);
static NEXT_ID: AtomicU64 = AtomicU64::new(1);

/// Locks a mutex even if a previous holder panicked.
fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

/// Returns a handle to the shared runtime, creating it on first use.
fn runtime() -> Option<Handle> {
    let mut guard = lock(&RUNTIME);
    if guard.is_none() {
        let _ = rustls::crypto::ring::default_provider().install_default();
        *guard = tokio::runtime::Builder::new_multi_thread().worker_threads(2).enable_all().build().ok();
    }
    guard.as_ref().map(|runtime| runtime.handle().clone())
}

/// Parses a JSON argument passed from the JVM.
unsafe fn read(config: *const c_char) -> Option<Value> {
    if config.is_null() {
        return None;
    }
    serde_json::from_slice(CStr::from_ptr(config).to_bytes()).ok()
}

/// Converts a string to a heap pointer owned by the caller.
fn give(text: String) -> *mut c_char {
    CString::new(text.replace('\0', "")).map(CString::into_raw).unwrap_or(std::ptr::null_mut())
}

/// Starts a background session and returns its id, or 0 on failure.
#[no_mangle]
pub unsafe extern "C" fn oa_open(config: *const c_char) -> u64 {
    catch_unwind(AssertUnwindSafe(|| {
        let Some(config) = read(config) else { return 0 };
        let Some(handle) = runtime() else { return 0 };
        let (sender, receiver) = channel();
        let events = net::Events(sender);
        let task = match config["kind"].as_str() {
            Some("soop") => handle.spawn(streaming::soop(config, events)),
            Some("toonation") => handle.spawn(streaming::toonation(config, events)),
            Some("weflab") => handle.spawn(streaming::weflab(config, events)),
            Some("twitch") => handle.spawn(streaming::twitch(config, events)),
            Some("youtube") => handle.spawn(streaming::youtube(config, events)),
            Some("cime") => handle.spawn(streaming::cime(config, events)),
            _ => return 0,
        };
        let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
        lock(&SESSIONS).insert(id, Session { events: Arc::new(Mutex::new(receiver)), task: task.abort_handle() });
        id
    }))
    .unwrap_or(0)
}

/// Waits for the next event of a session. Returns null on timeout.
#[no_mangle]
pub extern "C" fn oa_poll(id: u64, timeout_ms: u32) -> *mut c_char {
    catch_unwind(|| {
        let closed = || give(json!({ "type": "closed" }).to_string());
        let Some(events) = lock(&SESSIONS).get(&id).map(|session| session.events.clone()) else {
            return closed();
        };
        let received = lock(&events).recv_timeout(Duration::from_millis(timeout_ms.into()));
        match received {
            Ok(event) => give(event),
            Err(RecvTimeoutError::Timeout) => std::ptr::null_mut(),
            Err(RecvTimeoutError::Disconnected) => {
                forget(id);
                closed()
            }
        }
    })
    .unwrap_or(std::ptr::null_mut())
}

/// Runs a single blocking request and returns a JSON result.
#[no_mangle]
pub unsafe extern "C" fn oa_call(config: *const c_char) -> *mut c_char {
    catch_unwind(AssertUnwindSafe(|| {
        let failure = |code: &str, message: &str| json!({ "error": { "code": code, "message": message } });
        let Some(config) = read(config) else { return give(failure("config", "invalid config").to_string()) };
        let Some(handle) = runtime() else { return give(failure("runtime", "runtime unavailable").to_string()) };
        let (sender, receiver) = channel();
        handle.spawn(async move {
            let result = match config["kind"].as_str() {
                Some("soop_live") => streaming::soop_live(&config).await,
                Some("toonation_payload") => streaming::toonation_payload(&config).await,
                Some("toonation_streamer") => streaming::toonation_streamer(&config).await,
                Some("weflab_login") => streaming::weflab_login(&config).await,
                Some("twitch_info") => streaming::twitch_info(&config).await,
                Some("youtube_prepare") => streaming::youtube_prepare(&config).await,
                Some("youtube_channel") => streaming::youtube_channel(&config).await,
                _ => Err("unknown request".to_string()),
            };
            let _ = sender.send(result);
        });
        let result = receiver.recv().unwrap_or_else(|_| Err("shutdown: request was cancelled".to_string()));
        let body = match result {
            Ok(value) => json!({ "ok": value }),
            Err(message) => failure(message.split(':').next().unwrap_or("error"), &message),
        };
        give(body.to_string())
    }))
    .unwrap_or(std::ptr::null_mut())
}

/// Stops a session. Events already queued stay readable until `closed`.
#[no_mangle]
pub extern "C" fn oa_close(id: u64) {
    if let Some(session) = lock(&SESSIONS).get(&id) {
        session.task.abort();
    }
}

/// Releases a string returned by this library.
#[no_mangle]
pub unsafe extern "C" fn oa_free(pointer: *mut c_char) {
    if pointer.is_null() {
        return;
    }
    drop(CString::from_raw(pointer));
}

/// Stops every session and all runtime threads.
#[no_mangle]
pub extern "C" fn oa_shutdown() {
    lock(&SESSIONS).clear();
    let runtime = lock(&RUNTIME).take();
    if let Some(runtime) = runtime {
        runtime.shutdown_timeout(Duration::from_secs(3));
    }
}
