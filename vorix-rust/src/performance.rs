//! Rendering preferences and an event-driven frame clock. No sleeping in input handlers.
use std::time::{Duration, Instant};

pub const LIMITS: [u8; 6] = [0, 30, 45, 60, 90, 120];

#[derive(Copy, Clone, Debug, Eq, PartialEq)]
pub struct Settings {
    pub limit: u8,
    pub saver: bool,
    pub shadows: bool,
}
impl Default for Settings {
    fn default() -> Self {
        Self {
            limit: 0,
            saver: false,
            shadows: true,
        }
    }
}
impl Settings {
    pub fn active_limit(self) -> u8 {
        if self.saver {
            30
        } else {
            self.limit
        }
    }
    pub fn cast_shadows(self) -> bool {
        self.shadows && !self.saver
    }
    pub(crate) fn encode(self) -> [u8; 3] {
        [self.limit, self.saver as u8, self.shadows as u8]
    }
    pub(crate) fn decode(raw: &[u8]) -> Self {
        match *raw {
            [limit, saver @ 0..=1, shadows @ 0..=1] if LIMITS.contains(&limit) => Self {
                limit,
                saver: saver != 0,
                shadows: shadows != 0,
            },
            _ => Self::default(),
        }
    }
}

/// Advance from the scheduled *start*, not after swap. Late frames never
/// accumulate a backlog. A zero limit leaves pacing to EGL swap interval 1.
#[derive(Default)]
pub struct Pacer {
    next: Option<Instant>,
    limit: u8,
}
impl Pacer {
    pub fn delay(&self, now: Instant, limit: u8) -> Duration {
        self.next
            .filter(|_| self.limit == limit)
            .map_or(Duration::ZERO, |t| t.saturating_duration_since(now))
    }
    pub fn submitted(&mut self, start: Instant, limit: u8) {
        let anchor = self.next.filter(|_| self.limit == limit);
        self.limit = limit;
        self.next = if limit == 0 {
            None
        } else {
            let step = Duration::from_secs_f64(1. / f64::from(limit));
            // Absorb the looper's millisecond rounding without allowing a burst after idle.
            let t = anchor
                .filter(|&t| start.saturating_duration_since(t) < step / 2)
                .unwrap_or(start);
            Some(t + step)
        }
    }
}

#[derive(Default)]
pub struct Retry {
    at: Option<Instant>,
    failures: u8,
}
impl Retry {
    pub fn delay(&self, now: Instant) -> Duration {
        self.at
            .map_or(Duration::ZERO, |t| t.saturating_duration_since(now))
    }
    pub fn fallback(&self) -> bool {
        self.failures > 0
    }
    pub fn failed(&mut self, now: Instant) {
        self.at = Some(now + Duration::from_millis(100 << self.failures.min(5)));
        self.failures = self.failures.saturating_add(1);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn frame_budget_includes_render_time_and_does_not_drift_or_burst() {
        let mut c = Pacer::default();
        let t = Instant::now();
        for hz in LIMITS {
            assert!(c.delay(t, hz).is_zero());
            c.submitted(t, hz);
            if hz == 0 {
                assert!(c.delay(t, 0).is_zero());
                continue;
            }
            let step = Duration::from_secs_f64(1. / hz as f64);
            assert_eq!(c.delay(t + step / 2, hz), step - step / 2);
            c.submitted(t + step + Duration::from_millis(1), hz);
            assert!(c.delay(t + step * 2, hz).is_zero());
            let late = t + Duration::from_secs(60);
            c.submitted(late, hz);
            assert_eq!(c.delay(late, hz), step);
        }
    }
    #[test]
    fn graphics_failure_retries_with_backoff_and_resets_after_success() {
        let t = Instant::now();
        let mut r = Retry::default();
        for d in [100, 200, 400, 800, 1600, 3200, 3200] {
            r.failed(t);
            assert!(r.fallback());
            assert_eq!(r.delay(t), Duration::from_millis(d));
            assert!(r.delay(t + Duration::from_millis(d)).is_zero());
        }
        r = Retry::default();
        assert!(!r.fallback() && r.delay(t).is_zero());
    }
}

#[cfg(test)]
mod measurement_tests {
    use super::*;
    use crate::fps::Meter;

    #[test]
    fn ten_second_caps_with_millisecond_wakeups_include_frame_time() {
        for hz in [30, 60, 90, 120] {
            let mut pace = Pacer::default();
            let mut meter = Meter::default();
            let start = Instant::now();
            let end = start + Duration::from_secs(10);
            meter.toggle(start);
            let mut now = start;
            while now < end {
                let delay = pace.delay(now, hz);
                now += Duration::from_millis(delay.as_nanos().div_ceil(1_000_000) as u64);
                if now >= end {
                    break;
                }
                pace.submitted(now, hz);
                now += Duration::from_millis(4);
                meter.swapped(now);
            }
            assert!(meter.expire(end, false));
            let result = meter.result().unwrap();
            assert_eq!(result.fps, f64::from(hz));
            assert!((result.millis - 1000. / f64::from(hz)).abs() < 0.0001);
            assert!(!meter.live());
        }
    }
}
