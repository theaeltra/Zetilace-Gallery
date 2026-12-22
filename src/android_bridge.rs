use std::sync::OnceLock;
use std::sync::mpsc::{Receiver, SyncSender, sync_channel};

use jni::objects::{GlobalRef, JByteArray, JClass, JObject, JString, JValue};
use jni::sys::jobject;
use jni::{JNIEnv, JavaVM};

pub enum BridgeEvent {
    Library(String),
    Thumbnail { uri: String, bytes: Vec<u8> },
    ThumbnailFailed { uri: String },
    Preview { uri: String, bytes: Vec<u8> },
    PreviewFailed { uri: String, message: String },
}

struct Bridge {
    vm: JavaVM,
    activity: GlobalRef,
}

static EVENT_TX: OnceLock<SyncSender<BridgeEvent>> = OnceLock::new();
static BRIDGE: OnceLock<Bridge> = OnceLock::new();

/// Initializes the JNI bridge to `GalleryActivity` and returns the receiver for
/// events posted by the Java side.
pub fn init(app: &slint::android::AndroidApp) -> Result<Receiver<BridgeEvent>, String> {
    let (sender, receiver) = sync_channel(512);
    let _ = EVENT_TX.set(sender);

    let context = ndk_context::android_context();
    let vm = unsafe { JavaVM::from_raw(context.vm().cast()) }
        .map_err(|error| format!("Java VM is unavailable: {error}"))?;
    let env = vm
        .attach_current_thread()
        .map_err(|error| format!("Could not attach JNI thread: {error}"))?;
    let raw = unsafe { JObject::from_raw(app.activity_as_ptr() as jobject) };
    let activity = env.new_global_ref(&raw);
    // `raw` is the global reference owned by AndroidApp; only drop our own
    // wrapper without deleting that reference.
    std::mem::forget(raw);
    let activity = activity.map_err(|error| format!("Activity is unavailable: {error}"))?;
    drop(env);

    BRIDGE
        .set(Bridge { vm, activity })
        .map_err(|_| "Android bridge was already initialized".to_string())?;
    Ok(receiver)
}

fn send_event(event: BridgeEvent) {
    if let Some(sender) = EVENT_TX.get() {
        let _ = sender.try_send(event);
    }
}

fn with_activity<F>(call: F)
where
    F: FnOnce(&mut JNIEnv<'_>, &GlobalRef) -> jni::errors::Result<()>,
{
    let Some(bridge) = BRIDGE.get() else {
        return;
    };
    let Ok(mut env) = bridge.vm.attach_current_thread() else {
        return;
    };
    if call(&mut env, &bridge.activity).is_err() {
        let _ = env.exception_clear();
    }
}

fn call_void(method: &str, signature: &str) {
    with_activity(|env, activity| {
        env.call_method(activity, method, signature, &[])?;
        Ok(())
    });
}

pub fn request_permissions() {
    call_void("requestGalleryPermissions", "()V");
}

pub fn open_folder_picker() {
    call_void("openGalleryFolderPicker", "()V");
}

pub fn open_settings() {
    call_void("openGallerySettings", "()V");
}

pub fn clear_folder() {
    call_void("clearGalleryFolder", "()V");
}

pub fn refresh() {
    call_void("refreshGallery", "()V");
}

pub fn load_thumbnails(uris: &[String], size: i32) {
    if uris.is_empty() {
        return;
    }
    with_activity(|env, activity| {
        let array = env.new_object_array(uris.len() as i32, "java/lang/String", JObject::null())?;
        for (index, uri) in uris.iter().enumerate() {
            let java_uri = env.new_string(uri)?;
            env.set_object_array_element(&array, index as i32, &java_uri)?;
        }
        let array_object: &JObject = &array;
        env.call_method(
            activity,
            "loadThumbnails",
            "([Ljava/lang/String;I)V",
            &[JValue::Object(array_object), JValue::Int(size)],
        )?;
        Ok(())
    });
}

pub fn load_preview(uri: &str) {
    with_activity(|env, activity| {
        let java_uri = env.new_string(uri)?;
        env.call_method(
            activity,
            "loadPreview",
            "(Ljava/lang/String;)V",
            &[JValue::Object(&java_uri)],
        )?;
        Ok(())
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_GalleryActivity_nativeGalleryLoaded(
    mut env: JNIEnv,
    _class: JClass,
    payload: JString,
) {
    let Ok(text) = env.get_string(&payload) else {
        return;
    };
    send_event(BridgeEvent::Library(String::from(text)));
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_GalleryActivity_nativeThumbnailReady(
    mut env: JNIEnv,
    _class: JClass,
    uri: JString,
    data: JByteArray,
) {
    let Ok(uri_text) = env.get_string(&uri) else {
        return;
    };
    let uri = String::from(uri_text);
    let Ok(bytes) = env.convert_byte_array(&data) else {
        return;
    };
    if !bytes.is_empty() {
        send_event(BridgeEvent::Thumbnail { uri, bytes });
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_GalleryActivity_nativeThumbnailFailed(
    mut env: JNIEnv,
    _class: JClass,
    uri: JString,
) {
    let Ok(uri_text) = env.get_string(&uri) else {
        return;
    };
    let uri = String::from(uri_text);
    send_event(BridgeEvent::ThumbnailFailed { uri });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_GalleryActivity_nativePreviewReady(
    mut env: JNIEnv,
    _class: JClass,
    uri: JString,
    data: JByteArray,
) {
    let Ok(uri_text) = env.get_string(&uri) else {
        return;
    };
    let uri = String::from(uri_text);
    let Ok(bytes) = env.convert_byte_array(&data) else {
        return;
    };
    if !bytes.is_empty() {
        send_event(BridgeEvent::Preview { uri, bytes });
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_GalleryActivity_nativePreviewFailed(
    mut env: JNIEnv,
    _class: JClass,
    uri: JString,
    message: JString,
) {
    let Ok(uri_text) = env.get_string(&uri) else {
        return;
    };
    let uri = String::from(uri_text);
    let message = env
        .get_string(&message)
        .map(String::from)
        .unwrap_or_else(|_| "Preview is not available for this item".to_string());
    send_event(BridgeEvent::PreviewFailed { uri, message });
}
