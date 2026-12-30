//! Android platform boundary. NativeActivity owns the window, Rust owns editor state.
use crate::{
    editor::{Editor, Panel},
    graphics::Renderer,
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
    io::Write,
    os::fd::FromRawFd,
    time::{Duration, Instant},
};

fn export(app: &AndroidApp, bytes: &[u8]) -> JResult<()> {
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
            let mut file=unsafe {std::fs::File::from_raw_fd(fd)};
            file.write_all(bytes).map_err(|_|jni::errors::Error::NullPtr("write failed"))?;
            drop(file);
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
    let mut renderer: Option<Renderer> = None;
    let mut resumed = false;
    let mut exiting = false;
    let mut redraw = true;
    let mut first_frame = true;
    while !exiting {
        let now = Instant::now();
        let message_timeout = e.message.map(|(_, start)| {
            Duration::from_millis(1600).saturating_sub(now.duration_since(start))
        });
        let frame_timeout = if resumed && renderer.is_some() {
            if e.play.is_some() {
                // eglSwapInterval already paces playback. Adding 16 ms after
                // every submission can skip the next display refresh.
                Some(Duration::ZERO)
            } else {
                e.fps.timeout(now)
            }
        } else {
            None
        };
        // Sleep when nothing needs to be drawn. Timed sampling uses the EGL swap interval.
        let timeout = frame_timeout.into_iter().chain(message_timeout).min();
        app.poll_events(timeout, |event| {
            if let PollEvent::Main(ev) = event {
                redraw = true;
                match ev {
                    MainEvent::InitWindow { .. } => {
                        e.fps.reset();
                        renderer.take();
                        if let Some(win) = app.native_window() {
                            // The current window remains valid until TerminateWindow.
                            renderer = unsafe {
                                Renderer::new(win.ptr().as_ptr().cast(), win.width(), win.height())
                            }
                            .map_err(|err| eprintln!("VORIX EGL: {err}"))
                            .ok();
                        }
                    }
                    MainEvent::TerminateWindow { .. } => {
                        e.fps.reset();
                        e.cancel();
                        renderer.take();
                    }
                    MainEvent::Resume { .. } => resumed = true,
                    MainEvent::Pause | MainEvent::Stop => {
                        e.fps.reset();
                        e.cancel();
                        resumed = false;
                        e.play = None;
                    }
                    MainEvent::LostFocus => {
                        e.cancel();
                        e.fps.reset();
                    }
                    MainEvent::Destroy => {
                        e.cancel();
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
        if e.export {
            e.export = false;
            if AndroidApp::sdk_version() < 29 {
                e.note("يتطلب أندرويد ١٠")
            } else if export(&app, e.scene.obj().as_bytes()).is_ok() {
                e.note("تم التصدير إلى التنزيلات")
            } else {
                e.note("تعذّر التصدير")
            }
        }
        if e.message
            .is_some_and(|(_, start)| start.elapsed() >= Duration::from_millis(1600))
        {
            e.message = None;
            redraw = true
        }
        let paint_badge = e.fps.expire(Instant::now(), e.play.is_some());
        let draw_scene = redraw || e.play.is_some() || e.fps.continuous();
        if resumed && (draw_scene || paint_badge) {
            if let Some(gl) = renderer.as_mut() {
                let rect = app.content_rect();
                if !gl.frame(&e, Some([rect.left, rect.top, rect.right, rect.bottom])) {
                    renderer.take();
                    e.fps.reset();
                } else if draw_scene {
                    let completed = Instant::now();
                    if first_frame {
                        first_frame = false;
                        e.fps.startup(completed);
                    }
                    e.fps.swapped(completed);
                }
            }
            redraw = false;
        }
    }
}
