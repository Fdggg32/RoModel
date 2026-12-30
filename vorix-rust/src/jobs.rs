//! A sleeping worker with at most one outstanding request. No JVM or GL
//! references are sent with a scene. Arc-backed meshes detach on the next edit.
use std::{
    io,
    sync::mpsc::{self, Receiver, Sender, TryRecvError},
    thread::{self, JoinHandle},
};

pub struct Worker<T, R> {
    tx: Option<Sender<T>>,
    rx: Receiver<R>,
    handle: Option<JoinHandle<()>>,
    busy: bool,
}
impl<T: Send + 'static, R: Send + 'static> Worker<T, R> {
    pub fn new(
        name: &str,
        mut run: impl FnMut(T) -> R + Send + 'static,
        wake: impl Fn() + Send + 'static,
    ) -> io::Result<Self> {
        let (tx, queue) = mpsc::channel();
        let (done, rx) = mpsc::channel();
        let handle = thread::Builder::new()
            .name(name.to_owned())
            .spawn(move || {
                while let Ok(task) = queue.recv() {
                    if done.send(run(task)).is_err() {
                        break;
                    }
                    wake();
                }
            })?;
        Ok(Self {
            tx: Some(tx),
            rx,
            handle: Some(handle),
            busy: false,
        })
    }
    pub fn busy(&self) -> bool {
        self.busy
    }
    pub fn submit(&mut self, job: T) -> bool {
        if self.busy {
            return false;
        }
        self.busy = self.tx.as_ref().is_some_and(|q| q.send(job).is_ok());
        self.busy
    }
    pub fn poll(&mut self, wait: bool) -> Option<io::Result<R>> {
        if !self.busy {
            return None;
        }
        let result = if wait {
            self.rx.recv().ok()
        } else {
            match self.rx.try_recv() {
                Ok(value) => Some(value),
                Err(TryRecvError::Empty) => return None,
                Err(TryRecvError::Disconnected) => None,
            }
        };
        self.busy = false;
        Some(result.ok_or_else(|| io::Error::other("worker closed")))
    }
}
impl<T, R> Drop for Worker<T, R> {
    fn drop(&mut self) {
        self.tx.take();
        // android_main must not return while a worker can still wake its looper.
        if let Some(h) = self.handle.take() {
            let _ = h.join();
        }
    }
}
