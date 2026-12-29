use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use adblock::Engine;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jlong, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

#[no_mangle]
pub extern "system" fn Java_com_spotshield_browser_shields_NativeAdblockBridge_nativeCreateEngine(
    mut env: JNIEnv,
    _class: JClass,
    rules: JString,
) -> jlong {
    let rules_str: String = match env.get_string(&rules) {
        Ok(s) => s.into(),
        Err(_) => return 0,
    };

    let mut filter_set = FilterSet::new(false);
    filter_set.add_filters(rules_str.lines(), ParseOptions::default());
    let engine = Engine::from_filter_set(filter_set, true);
    Box::into_raw(Box::new(engine)) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_spotshield_browser_shields_NativeAdblockBridge_nativeShouldBlock(
    mut env: JNIEnv,
    _class: JClass,
    engine_ptr: jlong,
    url: JString,
    source_url: JString,
    request_type: JString,
) -> jboolean {
    if engine_ptr == 0 {
        return JNI_FALSE;
    }

    let engine = unsafe { &*(engine_ptr as *const Engine) };
    let url_str: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    let source_str: String = match env.get_string(&source_url) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    let type_str: String = match env.get_string(&request_type) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };

    match Request::new(&url_str, &source_str, &type_str) {
        Ok(req) => {
            let result = engine.check_network_request(&req);
            if result.matched {
                JNI_TRUE
            } else {
                JNI_FALSE
            }
        }
        Err(_) => JNI_FALSE,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_spotshield_browser_shields_NativeAdblockBridge_nativeCosmeticCss(
    mut env: JNIEnv,
    _class: JClass,
    engine_ptr: jlong,
    url: JString,
) -> jni::sys::jstring {
    if engine_ptr == 0 {
        return env.new_string("").map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut());
    }
    let engine = unsafe { &*(engine_ptr as *const Engine) };
    let url_str: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return env.new_string("").map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut()),
    };
    let resources = engine.url_cosmetic_resources(&url_str);
    let css = if resources.hide_selectors.is_empty() {
        String::new()
    } else {
        let joined = resources.hide_selectors.into_iter().collect::<Vec<_>>().join(", ");
        format!("{joined} {{ display: none !important; }}")
    };
    env.new_string(css).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_spotshield_browser_shields_NativeAdblockBridge_nativeDestroyEngine(
    _env: JNIEnv,
    _class: JClass,
    engine_ptr: jlong,
) {
    if engine_ptr != 0 {
        unsafe {
            drop(Box::from_raw(engine_ptr as *mut Engine));
        }
    }
}
