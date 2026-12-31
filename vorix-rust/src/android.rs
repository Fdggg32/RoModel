//! Android platform boundary. NativeActivity owns the window, Rust owns editor state.
use crate::{
    display::Api,
    editor::{Editor, Panel},
    graphics::Renderer,
    jobs::Worker,
    performance::{Pacer, Retry},
    scene::Scene,
    studio::Studio,
    ui::hit,
};
use android_activity::{
    input::{InputEvent, KeyAction, Keycode, MotionAction},
    AndroidApp, InputStatus, MainEvent, PollEvent,
};
use glam::vec2;
use jni::{
    errors::Result as JResult,
    objects::{JObject, JValue},
    JavaVM,
};
use std::{
    io::BufWriter,
    os::fd::FromRawFd,
    time::{Duration, Instant},
};

fn export(app: &AndroidApp, scene: Scene) -> JResult<()> {
    // These handles are borrowed for the duration of android_main, and never deleted by us.
    let vm = unsafe { JavaVM::from_raw(app.vm_as_ptr().cast())? };
    let mut env = vm.attach_current_thread()?;
    let activity = unsafe { JObject::from_raw(app.activity_as_ptr().cast()) };
    let result=env.with_local_frame(48,|env| -> JResult<()> {
        let resolver=env.call_method(&activity,"getContentResolver","()Landroid/content/ContentResolver;",&[])?.l()?;
        let downloads=env.get_static_field("android/provider/MediaStore$Downloads","EXTERNAL_CONTENT_URI","Landroid/net/Uri;")?.l()?;
        let fields=env.new_object("android/content/ContentValues","()V",&[])?;
        let put=|env:&mut jni::JNIEnv<'_>,k:&str,v:&str|->JResult<()> {
            let k=env.new_string(k)?;
            let v=env.new_string(v)?;
            env.call_method(&fields,"put","(Ljava/lang/String;Ljava/lang/String;)V",&[JValue::Object(&k),JValue::Object(&v)])?;
            Ok(())
        };
        put(env,"_display_name","VORIX-Scene.obj")?;
        put(env,"mime_type","model/obj")?;
        put(env,"is_pending","1")?;
        let uri=env.call_method(&resolver,"insert","(Landroid/net/Uri;Landroid/content/ContentValues;)Landroid/net/Uri;",
            &[JValue::Object(&downloads),JValue::Object(&fields)])?.l()?;
        if uri.is_null(){return Err(jni::errors::Error::NullPtr("MediaStore insert"))}
        let result=(||->JResult<()>{
            let mode=env.new_string("w")?;
            let parcel=env.call_method(&resolver,"openFileDescriptor","(Landroid/net/Uri;Ljava/lang/String;)Landroid/os/ParcelFileDescriptor;",
                &[JValue::Object(&uri),JValue::Object(&mode)])?.l()?;
            let fd=env.call_method(&parcel,"detachFd","()I",&[])?.i()?;
            if fd<0 {return Err(jni::errors::Error::NullPtr("invalid descriptor"))}
            // detachFd transfers sole ownership to File, including on write errors.
            let file=unsafe {std::fs::File::from_raw_fd(fd)};
            scene.write_obj(BufWriter::with_capacity(32*1024,file)).map_err(|_|jni::errors::Error::NullPtr("write failed"))?;
            env.call_method(&fields,"clear","()V",&[])?;
            put(env,"is_pending","0")?;
            let null=JObject::null();
            let count=env.call_method(&resolver,"update","(Landroid/net/Uri;Landroid/content/ContentValues;Ljava/lang/String;[Ljava/lang/String;)I",
                &[JValue::Object(&uri),JValue::Object(&fields),JValue::Object(&null),JValue::Object(&null)])?.i()?;
            if count!=1 {return Err(jni::errors::Error::NullPtr("publish failed"))}
            Ok(())
        })();
        if result.is_err(){
            env.exception_clear()?;
            let null=JObject::null();
            let _=env.call_method(&resolver,"delete","(Landroid/net/Uri;Ljava/lang/String;[Ljava/lang/String;)I",
                &[JValue::Object(&uri), JValue::Object(&null),JValue::Object(&null)]);
        }
        result
    });
    if result.is_err() {
        env.exception_clear()?;
    }
    result
}

// One owner for the native surface. Drop it before connecting a different API.
enum Screen {
    Legacy(Box<Renderer>),
    Advanced(Box<Studio>),
}
struct Window {
    screen: Screen,
    requested: Api,
    resolution: u32,
    extent: (i32, i32),
}
impl Window {
    fn create(app: &AndroidApp, e: &mut Editor, recovery: bool) -> Option<Self> {
        let win = app.native_window()?;
        let (w, h) = (win.width(), win.height());
        if w <= 0 || h <= 0 {
            return None;
        }
        let ptr = win.ptr().as_ptr().cast();
        let requested = e.display.api;
        let resolution = e.display.resolution(e.settings.saver);
        let first = if recovery {
            Api::Compatibility
        } else {
            requested
        };
        for &api in first.candidates() {
            // android_main owns the window through TerminateWindow. Each failed
            // attempt frees its resources before trying the next API.
            let attempt = unsafe {
                match api {
                    Api::Compatibility => Renderer::new(ptr, w, h, !recovery && !e.settings.saver)
                        .map(|r| Screen::Legacy(Box::new(r))),
                    _ => Studio::new(ptr, w, h, api, resolution)
                        .map(|r| Screen::Advanced(Box::new(r))),
                }
            };
            match attempt {
                Ok(screen) => {
                    e.active_api = api;
                    return Some(Self {
                        screen,
                        requested,
                        resolution,
                        extent: (w, h),
                    });
                }
                Err(err) => eprintln!("VORIX {api:?} unavailable {err}"),
            }
        }
        None
    }
    fn frame(&mut self, e: &Editor, rect: Option<[i32; 4]>) -> bool {
        match &mut self.screen {
            Screen::Legacy(r) => r.frame(e, rect),
            Screen::Advanced(r) => match r.frame(e, rect) {
                Ok(()) => true,
                Err(err) => {
                    eprintln!("VORIX display {err}");
                    false
                }
            },
        }
    }
}
fn input(app: &AndroidApp, window: &Window, e: &mut Editor) {
    let (origin, scale, size, hits) = match &window.screen {
        Screen::Legacy(r) => (r.origin, r.scale, r.size, &r.hits),
        Screen::Advanced(r) => (r.origin, r.scale, r.size, &r.hits),
    };
    let Ok(mut events) = app.input_events_iter() else {
        return;
    };
    while events.next(|event| match event {
        InputEvent::MotionEvent(m) if m.pointer_count() > 0 => {
            let pos = |i| {
                let p = m.pointer_at_index(i);
                (vec2(p.x(), p.y()) - origin) / scale
            };
            let p = pos(0);
            match m.action() {
                MotionAction::Down => e.start(p, size, hit(hits, p)),
                MotionAction::Move | MotionAction::PointerDown if m.pointer_count() >= 2 => {
                    e.two_fingers(p, pos(1), size)
                }
                MotionAction::Move => e.motion(p, size),
                MotionAction::Up => e.end(p, size, hit(hits, p)),
                MotionAction::PointerUp | MotionAction::Cancel => e.cancel(),
                _ => (),
            }
            InputStatus::Handled
        }
        InputEvent::KeyEvent(k)
            if k.key_code() == Keycode::Back
                && (e.panel != Panel::Closed
                    || e.play.is_some()
                    || e.edit_mode().is_some()
                    || e.selecting_objects()
                    || e.tool == crate::editor::Tool::Sculpt) =>
        {
            if k.action() == KeyAction::Up {
                if e.edit.as_ref().is_some_and(|edit| edit.settings) {
                    e.cancel();
                    e.act(crate::editor::Action::EditSettings)
                } else if e.panel == Panel::Closed && e.selecting_objects() {
                    e.cancel();
                    e.act(crate::editor::Action::ToggleGroup)
                } else if e.panel == Panel::Closed && e.edit_mode().is_some() {
                    e.cancel();
                    e.act(crate::editor::Action::ToggleEdit);
                } else if e.panel == Panel::Closed
                    && e.play.is_none()
                    && e.tool == crate::editor::Tool::Sculpt
                {
                    e.cancel();
                    e.act(crate::editor::Action::Use(crate::editor::Tool::Orbit));
                }
                e.panel = Panel::Closed;
                e.play = None;
            }
            InputStatus::Handled
        }
        _ => InputStatus::Unhandled,
    }) {}
}

#[no_mangle]
fn android_main(app: AndroidApp) {
    let Some(path) = app.internal_data_path() else {
        return;
    };
    let _ = std::fs::create_dir_all(&path);
    let mut e = Editor::new(path);
    let wake = app.create_waker();
    if let Err(err) = e.background_saves(move || wake.wake()) {
        eprintln!("VORIX synchronous save fallback {err}");
    }
    let wake = app.create_waker();
    if let Err(err) = e.background_solids(move || wake.wake()) {
        eprintln!("VORIX synchronous geometry fallback {err}");
    }
    // The activity is a global JNI reference. Each export attaches on its own
    // worker and is joined before android_main returns. Never borrow the UI's JNIEnv.
    let mut exports: Option<Worker<Scene, bool>> = None;
    let mut renderer: Option<Window> = None;
    let (mut resumed, mut window, mut exiting) = (false, false, false);
    let (mut redraw, mut badge, mut first) = (true, false, true);
    let mut pace = Pacer::default();
    let mut retry = Retry::default();
    const NOTE: Duration = Duration::from_millis(1600);
    while !exiting {
        let now = Instant::now();
        let mut timeout = None;
        if resumed && window {
            if renderer.is_none() {
                timeout = Some(retry.delay(now));
            } else {
                let active = e.play.is_some() || e.fps.continuous();
                let frame =
                    (redraw || badge || active).then(|| pace.delay(now, e.settings.active_limit()));
                let clock = if active {
                    e.fps.deadline(now)
                } else {
                    e.fps.timeout(now)
                };
                timeout = frame.into_iter().chain(clock).min();
            }
        }
        let note = e
            .message
            .map(|(_, start)| NOTE.saturating_sub(now.saturating_duration_since(start)));
        // Android's poll timeout truncates to integer milliseconds. Round up
        // here so the last fraction never causes a spin on a capped display.
        let wait = timeout
            .into_iter()
            .chain(note)
            .min()
            .map(|t| Duration::from_millis(t.as_nanos().div_ceil(1_000_000) as u64));
        app.poll_events(wait, |event| {
            if let PollEvent::Main(ev) = event {
                redraw = true;
                match ev {
                    MainEvent::InitWindow { .. } => {
                        window = true;
                        renderer.take();
                        retry = Retry::default();
                        pace = Pacer::default();
                        e.fps.reset();
                    }
                    MainEvent::WindowResized { .. } => {
                        if e.active_api == Api::Vulkan
                            && renderer.as_ref().is_some_and(|r| {
                                app.native_window()
                                    .is_some_and(|w| r.extent != (w.width(), w.height()))
                            })
                        {
                            renderer.take();
                            e.cancel();
                            e.fps.reset();
                            retry = Retry::default();
                            pace = Pacer::default();
                        }
                    }
                    MainEvent::TerminateWindow { .. } => {
                        window = false;
                        e.fps.reset();
                        e.cancel();
                        renderer.take();
                    }
                    MainEvent::Resume { .. } => {
                        resumed = true;
                        pace = Pacer::default();
                    }
                    MainEvent::Pause | MainEvent::Stop => {
                        e.fps.reset();
                        e.cancel();
                        e.poll_solids(true);
                        e.flush(false);
                        resumed = false;
                        e.play = None;
                    }
                    MainEvent::SaveState { .. } => {
                        e.cancel();
                        e.poll_solids(true);
                        e.flush(false);
                    }
                    MainEvent::LostFocus => {
                        e.cancel();
                        e.fps.reset();
                    }
                    MainEvent::Destroy => {
                        e.cancel();
                        e.poll_solids(true);
                        e.flush(false);
                        renderer.take();
                        exiting = true;
                    }
                    MainEvent::InputAvailable => {
                        if let Some(gl) = renderer.as_ref() {
                            input(&app, gl, &mut e)
                        } else if let Ok(mut it) = app.input_events_iter() {
                            while it.next(|_| InputStatus::Unhandled) {}
                        }
                    }
                    _ => (),
                }
            }
        });
        if exiting {
            break;
        }
        redraw |= e.poll_solids(false);
        redraw |= e.poll_saves();
        if let Some(done) = exports.as_mut().and_then(|w| w.poll(false)) {
            e.note(if matches!(done, Ok(true)) {
                "تم التصدير إلى التنزيلات"
            } else {
                "تعذّر التصدير"
            });
            redraw = true;
        }
        if let Some(scene) = e.export.take() {
            if AndroidApp::sdk_version() < 29 {
                e.note("يتطلب أندرويد ١٠");
            } else {
                if exports.is_none() {
                    let wake = app.create_waker();
                    let activity = app.clone();
                    exports = Worker::new(
                        "vorix-obj",
                        move |scene| export(&activity, scene).is_ok(),
                        move || wake.wake(),
                    )
                    .ok();
                }
                match exports.as_mut() {
                    Some(job) if job.busy() => e.note("التصدير جارٍ بالفعل"),
                    Some(job) => e.note(if job.submit(scene) {
                        "جارٍ تصدير المجسمات"
                    } else {
                        "تعذّر التصدير"
                    }),
                    None => e.note("تعذّر التصدير"),
                }
            }
        }
        if e.message.is_some_and(|(_, start)| start.elapsed() >= NOTE) {
            e.message = None;
            redraw = true;
        }
        if !resumed || !window {
            continue;
        }
        if renderer.as_ref().is_some_and(|r| {
            r.requested != e.display.api || r.resolution != e.display.resolution(e.settings.saver)
        }) {
            renderer.take();
            e.cancel();
            e.fps.reset();
            retry = Retry::default();
            pace = Pacer::default();
            redraw = true;
        }
        if renderer.is_none() && retry.delay(Instant::now()).is_zero() {
            renderer = Window::create(&app, &mut e, retry.fallback());
            if renderer.is_none() {
                retry.failed(Instant::now());
                continue;
            }
            if retry.fallback() && e.message.is_none() {
                e.note("استُعيد العرض")
            }
            redraw = true;
        }
        let Some(gl) = renderer.as_mut() else {
            continue;
        };
        let now = Instant::now();
        badge |= e.fps.expire(now, e.play.is_some());
        let draw = redraw || e.play.is_some() || e.fps.continuous();
        let limit = e.settings.active_limit();
        if (!draw && !badge) || !pace.delay(now, limit).is_zero() {
            continue;
        }
        let rect = app.content_rect();
        if !gl.frame(&e, Some([rect.left, rect.top, rect.right, rect.bottom])) {
            renderer.take();
            e.fps.reset();
            e.cancel();
            retry.failed(Instant::now());
            continue;
        }
        retry = Retry::default();
        pace.submitted(now, limit);
        if draw {
            let completed = Instant::now();
            if first {
                first = false;
                if !e.settings.saver && !e.fps.continuous() {
                    e.fps.startup(completed);
                }
            }
            e.fps.record_swap(completed, e.play.is_some() || e.moving());
        }
        redraw = false;
        badge = false;
    }
}
