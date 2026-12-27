use std::collections::BTreeMap;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use jni::sys::jlong;

use crate::BridgeError;

/// Never reused, so a stale handle cannot reach a newer object of any type.
static NEXT_HANDLE: AtomicI64 = AtomicI64::new(1);

/// Objects owned by Kotlin through opaque handles.
pub struct Registry<T>(Mutex<BTreeMap<jlong, Arc<T>>>);

impl<T> Registry<T> {
    pub const fn new() -> Self {
        Self(Mutex::new(BTreeMap::new()))
    }

    pub fn insert(&self, value: T) -> jlong {
        let handle = NEXT_HANDLE.fetch_add(1, Ordering::Relaxed);
        self.lock().insert(handle, Arc::new(value));
        handle
    }

    pub fn get(&self, handle: jlong) -> Result<Arc<T>, BridgeError> {
        self.lock()
            .get(&handle)
            .cloned()
            .ok_or(BridgeError::Argument("closed or unknown handle"))
    }

    /// The object is freed once calls that still use it have returned.
    pub fn remove(&self, handle: jlong) -> Option<Arc<T>> {
        self.lock().remove(&handle)
    }

    fn lock(&self) -> MutexGuard<'_, BTreeMap<jlong, Arc<T>>> {
        self.0.lock().unwrap_or_else(PoisonError::into_inner)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn handles_are_checked_and_never_reused() {
        let first = Registry::new();
        let second = Registry::new();
        let a = first.insert("a");
        let b = second.insert("b");
        assert_ne!(a, b);
        assert!(first.get(b).is_err());
        let held = first.get(a).unwrap();
        assert!(first.remove(a).is_some());
        assert!(first.remove(a).is_none());
        assert!(first.get(a).is_err());
        assert_eq!(*held, "a");
        assert_ne!(first.insert("c"), a);
    }
}
