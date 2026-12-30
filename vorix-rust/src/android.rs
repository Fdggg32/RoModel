//! Android platform boundary. NativeActivity owns the window, Rust owns editor state.
use crate::{
    editor::{Editor, Panel},
    graphics::Renderer,
    jobs::Worker,
    performance::{Pacer, Retry},
    scene::Scene,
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

fn input(app: &AndroidApp, gl: &Renderer, e: &mut Editor) {
    let Ok(mut events) = app.input_events_iter() else {
        return;
    };
    while events.next(|event| match event {
        InputEvent::MotionEvent(m) if m.pointer_count() > 0 => {
            let pos = |i| {
                let p = m.pointer_at_index(i);
                (vec2(p.x(), p.y()) - gl.origin) / gl.scale
            };
            let p = pos(0);
            match m.action() {
                MotionAction::Down => e.start(p, gl.size, hit(&gl.hits, p)),
                MotionAction::Move | MotionAction::PointerDown if m.pointer_count() >= 2 => {
                    e.two_fingers(p, pos(1), gl.size)
                }
                MotionAction::Move => e.motion(p, gl.size),
                MotionAction::Up => e.end(p, gl.size, hit(&gl.hits, p)),
                MotionAction::PointerUp | MotionAction::Cancel => e.cancel(),
                _ => (),
            }
            InputStatus::Handled
        }
        InputEvent::KeyEvent(k)
            if k.key_code() == Keycode::Back && (e.panel != Panel::Closed || e.play.is_some()) =>
        {
            if k.action() == KeyAction::Up {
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
    // The activity is a global JNI reference. Each export attaches on its own
    // worker and is joined before android_main returns. Never borrow the UI's JNIEnv.
    let mut exports: Option<Worker<Scene, bool>> = None;
    let mut renderer: Option<Renderer> = None;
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
                        e.flush(false);
                        resumed = false;
                        e.play = None;
                    }
                    MainEvent::SaveState { .. } => {
                        e.cancel();
                        e.flush(false);
                    }
                    MainEvent::LostFocus => {
                        e.cancel();
                        e.fps.reset();
                    }
                    MainEvent::Destroy => {
                        e.cancel();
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
        if renderer.is_none() && retry.delay(Instant::now()).is_zero() {
            if let Some(win) = app.native_window() {
                // Retry against the current window only. After an EGL failure
                // use a basic configuration without requesting multisampling.
                renderer = unsafe {
                    Renderer::new(
                        win.ptr().as_ptr().cast(),
                        win.width(),
                        win.height(),
                        !retry.fallback(),
                    )
                }
                .map_err(|err| eprintln!("VORIX EGL {err}"))
                .ok();
            }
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
