//! Bound to one NativeActivity. Android owns the IME, accessibility and system
//! back stack. Only android_main touches the live Editor or a graphics context.
use super::*;
use crate::{
    editor::{Action, Panel},
    preview::Thumbnail,
    scene, storage,
    templates::Template,
};
use jni::{
    objects::{JClass, JString},
    sys::{jintArray, jlong},
    JNIEnv,
};
use std::sync::{
    atomic::{AtomicI64, Ordering},
    Mutex,
};
type Wake = Box<dyn Fn() + Send>;
static WAKE: Mutex<Option<Wake>> = Mutex::new(None);
static NEXT: AtomicI64 = AtomicI64::new(0);

pub(super) struct Workspace {
    visible: bool,
    available: bool,
}
impl Workspace {
    pub fn new(app: &AndroidApp) -> Self {
        let w = app.create_waker();
        NEXT.store(0, Ordering::Release);
        *WAKE.lock().unwrap() = Some(Box::new(move || w.wake()));
        Self {
            visible: false,
            available: true,
        }
    }
    pub fn visible(&self) -> bool {
        self.visible
    }
    pub fn sync(&mut self, app: &AndroidApp, e: &mut Editor) -> bool {
        if !self.available {
            return false;
        }
        let mut changed = false;
        if self.visible {
            let code = NEXT.swap(0, Ordering::AcqRel);
            if code == 0 {
                return false;
            }
            self.visible = false;
            e.reload_preferences();
            e.fps.reset();
            e.cancel();
            changed = true;
            if code == -11 {
                e.act(Action::Home);
            } else if e.on_home() {
                if let Some(t) = match code {
                    -1 => Some(Template::Empty),
                    -2 => Some(Template::Robot),
                    -3 => Some(Template::Island),
                    -4 => Some(Template::Rocket),
                    -5 => Some(Template::Example),
                    _ => None,
                } {
                    e.act(Action::Create(t));
                } else if (1..=i64::from(u32::MAX)).contains(&code) {
                    if e.home
                        .as_ref()
                        .is_some_and(|d| !d.ids.contains(&((code - 1) as usize)))
                    {
                        e.catalog(false, false);
                    }
                    e.act(Action::Project((code - 1) as usize));
                }
                if !e.on_home() && code < 0 {
                    let _ = call(
                        app,
                        "created",
                        "(JI)V",
                        &[JValue::Long(e.slot as i64 + 1), JValue::Int(-code as i32)],
                    );
                }
            }
        }
        let page = if e.on_home() {
            if e.home.as_ref().is_some_and(|d| d.library) {
                2
            } else {
                1
            }
        } else if std::mem::take(&mut e.preferences_requested) {
            3
        } else {
            return changed;
        };
        e.cancel();
        if call(
            app,
            "workspace",
            "(IZ)V",
            &[
                JValue::Int(page),
                JValue::Bool((e.on_home() && e.message.is_some()).into()),
            ],
        )
        .is_ok()
        {
            self.visible = true;
        } else {
            self.available = false;
            if !e.on_home() {
                e.act(Action::Open(Panel::Graphics));
            }
        }
        true
    }
}
impl Drop for Workspace {
    fn drop(&mut self) {
        *WAKE.lock().unwrap() = None;
    }
}
fn call(app: &AndroidApp, method: &str, sig: &str, args: &[JValue<'_, '_>]) -> JResult<()> {
    // The global activity reference belongs to NativeActivity for this loop.
    let vm = unsafe { JavaVM::from_raw(app.vm_as_ptr().cast())? };
    let mut env = vm.attach_current_thread()?;
    let act = unsafe { JObject::from_raw(app.activity_as_ptr().cast()) };
    let result = env.with_local_frame(12, |env| {
        env.call_method(&act, method, sig, args).map(|_| ())
    });
    if result.is_err() {
        env.exception_clear()?;
    }
    result
}
#[no_mangle]
pub extern "system" fn Java_com_logosforgestudios_vorix_rustlab_StudioActivity_submit(
    _: JNIEnv<'_>,
    _: JClass<'_>,
    code: jlong,
) {
    NEXT.store(code, Ordering::Release);
    if let Ok(guard) = WAKE.lock() {
        if let Some(wake) = guard.as_ref() {
            wake();
        }
    }
}
#[no_mangle]
pub extern "system" fn Java_com_logosforgestudios_vorix_rustlab_StudioActivity_thumbnail(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    root: JString<'_>,
    id: jlong,
) -> jintArray {
    let read = || -> Option<jintArray> {
        let id = u32::try_from(id).ok().filter(|x| *x != 0)?;
        let root: String = env.get_string(&root).ok()?.into();
        let path = std::path::Path::new(&root).join(format!("studio-{id}.json"));
        let scene = |p: &std::path::Path| storage::read(p).and_then(|b| scene::decode(&b));
        let s = scene(&path)
            .or_else(|_| scene(&path.with_extension("bak")))
            .ok()?;
        let preview = Thumbnail::from_scene(&s);
        let data = &preview.android_pixels;
        let arr = env.new_int_array(data.len() as i32).ok()?;
        env.set_int_array_region(&arr, 0, data).ok()?;
        Some(arr.into_raw())
    };
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(read))
        .ok()
        .flatten()
        .unwrap_or(std::ptr::null_mut())
}

/// Invoked on the activity's serial worker, never on the renderer or UI thread.
#[no_mangle]
pub extern "system" fn Java_com_logosforgestudios_vorix_rustlab_StudioActivity_importModel(
    mut env: JNIEnv<'_>,
    _: JClass<'_>,
    root: JString<'_>,
    cache: JString<'_>,
    names: JString<'_>,
) -> jni::sys::jstring {
    let mut run = || -> std::result::Result<u32, &'static str> {
        let mut string = |s: &JString<'_>| {
            env.get_string(s)
                .map(String::from)
                .map_err(|_| "تعذّرت قراءة اسم الملف")
        };
        let dir = string(&root)?;
        let tmp = string(&cache)?;
        let names = string(&names)?;
        crate::import::from_picker(
            std::path::Path::new(&dir),
            std::path::Path::new(&tmp),
            &names,
        )
    };
    let reply = match std::panic::catch_unwind(std::panic::AssertUnwindSafe(&mut run)) {
        Ok(Ok(id)) => id.to_string(),
        Ok(Err(e)) => e.to_owned(),
        Err(_) => "تعذّر استيراد الملف".to_owned(),
    };
    env.new_string(reply)
        .map_or(std::ptr::null_mut(), |s| s.into_raw())
}
