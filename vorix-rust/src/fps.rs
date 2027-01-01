//! Counts successfully swapped EGL frames. An on-demand editor can go idle for
//! arbitrarily long periods, so those gaps must never enter a fresh sample.
use std::time::{Duration, Instant};

const WINDOW: Duration = Duration::from_millis(500);
const IDLE: Duration = Duration::from_millis(750);
const STARTUP: Duration = Duration::from_secs(2);
const TEST: Duration = Duration::from_secs(10);

#[derive(Clone, Copy, Debug)]
pub struct Reading {
    pub fps: f64,
    pub millis: f64,
}

#[derive(Default)]
pub struct Meter {
    first: Option<Instant>,
    last: Option<Instant>,
    intervals: u32,
    reading: Option<Reading>,
    current: bool,
    until: Option<Instant>,
    manual: bool,
    swaps: u32,
    last_test: Option<Reading>,
    showing_mean: bool,
}

impl Meter {
    pub fn reading(&self) -> Option<Reading> {
        self.reading
    }
    pub fn live(&self) -> bool {
        self.current || self.until.is_some()
    }
    pub fn continuous(&self) -> bool {
        self.until.is_some()
    }

    pub fn result(&self) -> Option<Reading> {
        self.last_test
    }
    pub fn is_average(&self) -> bool {
        self.showing_mean
    }
    pub fn progress(&self, now: Instant) -> Option<f32> {
        self.until.filter(|_| self.manual).map(|t| {
            (1. - t.saturating_duration_since(now).as_secs_f32() / TEST.as_secs_f32()).clamp(0., 1.)
        })
    }
    pub fn deadline(&self, now: Instant) -> Option<Duration> {
        self.until.map(|t| t.saturating_duration_since(now))
    }

    fn begin(&mut self, now: Instant, length: Duration, manual: bool) {
        self.reset();
        self.showing_mean = false;
        self.reading = None;
        self.until = Some(now + length);
        self.manual = manual;
    }
    pub fn startup(&mut self, now: Instant) {
        self.begin(now, STARTUP, false)
    }

    pub fn toggle(&mut self, now: Instant) -> bool {
        if self.manual {
            self.reset();
            false
        } else {
            self.begin(now, TEST, true);
            true
        }
    }

    /// Keep the last complete reading, but never span a surface or lifecycle change.
    pub fn reset(&mut self) {
        if self.manual {
            self.reading = self.last_test;
            self.showing_mean = self.last_test.is_some();
        }
        self.swaps = 0;
        self.first = None;
        self.last = None;
        self.intervals = 0;
        self.current = false;
        self.until = None;
        self.manual = false;
    }

    /// Only timed measurements need continuous redraw. Outside them, wake
    /// once to mark a reading as idle and then sleep until the next event.
    pub fn timeout(&self, now: Instant) -> Option<Duration> {
        if self.continuous() {
            return Some(Duration::ZERO);
        }
        self.last.map(|t| (t + IDLE).saturating_duration_since(now))
    }

    /// True when the badge needs one last redraw. That repaint is not a sample.
    pub fn expire(&mut self, now: Instant, playing: bool) -> bool {
        let timed_out = match self.until {
            Some(t) => now >= t,
            None => !playing && self.last.is_some_and(|t| now.duration_since(t) >= IDLE),
        };
        if timed_out {
            let redraw = self.live();
            if self.manual && self.swaps > 0 {
                // Count every successful swap inside (start, end], including
                // any stalls in the denominator. Never average short sample rates.
                let seconds = TEST.as_secs_f64();
                self.last_test = Some(Reading {
                    fps: self.swaps as f64 / seconds,
                    millis: seconds * 1000. / self.swaps as f64,
                });
            }
            self.reset();
            return redraw;
        }
        false
    }

    pub fn swapped(&mut self, now: Instant) {
        self.record_swap(now, false)
    }
    pub fn record_swap(&mut self, now: Instant, active_motion: bool) {
        if let Some(end) = self.until.filter(|_| self.manual) {
            if now > end {
                return;
            }
            if now > end - TEST {
                self.swaps += 1;
            }
        }
        // Sparse taps are not a continuous render workload.
        if !active_motion
            && !self.continuous()
            && self.last.is_some_and(|last| {
                now.saturating_duration_since(last) > Duration::from_millis(160)
            })
        {
            self.reset();
        }
        self.last = Some(now);
        let Some(first) = self.first else {
            self.first = Some(now);
            return;
        };
        self.intervals += 1;
        let elapsed = now.duration_since(first);
        // Show a provisional value during a short gesture, then settle to half-second samples.
        let early = !self.current && self.intervals >= 3 && elapsed >= Duration::from_millis(120);
        if early
            || (elapsed >= WINDOW && (self.continuous() || active_motion || self.intervals >= 3))
        {
            self.showing_mean = false;
            let seconds = elapsed.as_secs_f64();
            let count = f64::from(self.intervals);
            self.reading = Some(Reading {
                fps: count / seconds,
                millis: seconds * 1000. / count,
            });
            self.current = true;
        }
        if elapsed >= WINDOW {
            self.first = Some(now);
            self.intervals = 0;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn counts_intervals_not_input_events_or_initial_frame() {
        for hz in [30, 60, 90, 120] {
            let mut m = Meter::default();
            let start = Instant::now();
            m.swapped(start);
            assert!(m.reading().is_none());
            for i in 1..=hz / 2 {
                m.swapped(start + Duration::from_secs_f64(i as f64 / hz as f64));
            }
            let r = m.reading().unwrap();
            assert!((r.fps - hz as f64).abs() < 0.001);
            assert!((r.millis - 1000. / hz as f64).abs() < 0.001);
        }
    }
    #[test]
    fn idle_badge_does_not_trigger_a_permanent_redraw_loop() {
        let mut m = Meter::default();
        let t = Instant::now();
        for i in 0..=25 {
            m.swapped(t + Duration::from_millis(i * 20));
        }
        assert!(m.live());
        assert!(!m.expire(t + Duration::from_millis(900), false));
        assert!(m.expire(t + Duration::from_secs(2), false));
        assert!(!m.live());
        assert_eq!(m.reading().unwrap().fps, 50.);
        assert!(m.timeout(t + Duration::from_secs(3)).is_none());
        assert!(!m.expire(t + Duration::from_secs(3), false));
        for i in 0..=15 {
            m.swapped(t + Duration::from_millis(65000 + i * 40));
        }
        assert_eq!(m.reading().unwrap().fps, 25.);
    }
    #[test]
    fn test_mode_handles_slow_frames_and_stops_or_cancels() {
        let t = Instant::now();
        let mut m = Meter::default();
        m.startup(t);
        assert!(m.expire(t + STARTUP, false));
        assert!(!m.continuous());
        assert!(m.toggle(t));
        m.swapped(t);
        assert!(!m.expire(t + Duration::from_secs(1), false));
        m.swapped(t + Duration::from_secs(1));
        assert_eq!(m.reading().unwrap().fps, 1.);
        assert!(m.expire(t + TEST, false));
        assert!(!m.continuous());
        assert!(m.toggle(t));
        assert!(!m.toggle(t));
        assert!(m.timeout(t).is_none());
    }

    #[test]
    fn ten_seconds_count_all_swaps_and_stalls_not_just_the_last_window() {
        let mut m = Meter::default();
        let t = Instant::now();
        m.toggle(t);
        m.swapped(t);
        // 5 seconds at 60, a 1 second stall and 4 seconds at 30.
        for i in 1..=300 {
            m.swapped(t + Duration::from_secs_f64(i as f64 / 60.));
        }
        assert_eq!(m.progress(t + Duration::from_secs(5)), Some(0.5));
        for i in 1..=120 {
            m.swapped(t + Duration::from_secs_f64(6. + i as f64 / 30.));
        }
        m.swapped(t + TEST + Duration::from_millis(2));
        assert!(m.expire(t + TEST, false));
        assert!(m.is_average());
        let avg = m.reading().unwrap();
        assert_eq!(avg.fps, 42.);
        assert!((avg.millis - 1000. / 42.).abs() < 0.0001);
        assert!(m.timeout(t + TEST).is_none());
        m.toggle(t + TEST);
        m.swapped(t + TEST + Duration::from_secs(1));
        m.reset();
        assert_eq!(m.result().unwrap().fps, 42.);
        assert_eq!(m.reading().unwrap().fps, 42.);
    }
    #[test]
    fn taps_never_report_idle_gaps_as_low_render_rate() {
        let mut m = Meter::default();
        let t = Instant::now();
        for i in 0..=10 {
            m.swapped(t + Duration::from_millis(300 * i));
        }
        assert!(m.reading().is_none());
        m.toggle(t + Duration::from_secs(4));
        m.reset();
        assert!(m.result().is_none());
    }
}
