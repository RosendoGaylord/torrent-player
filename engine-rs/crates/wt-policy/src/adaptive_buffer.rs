//! Adaptive playback look-ahead (`engine-go/adaptive_buffer.go`).
//!
//! The engine measures reader demand (bytes/s) after each sample second and
//! calls [`AdaptiveBuffer::observe`]. The returned window size becomes the
//! reader's forward budget for that tick. Pass the same controller across
//! samples; create a fresh one per playback reader.

use crate::constants::ADAPTIVE_BUFFER_MIN_BYTES;

/// Bounded headroom controller for variable reader demand.
///
/// Feedback uses measured rates. With `burst_aware`, dual fast/slow EWMA
/// tracks keep headroom across longer bursts.
#[derive(Clone, Debug, Default)]
pub struct AdaptiveBuffer {
    mean: f64,
    variance: f64,
    window: i64,
    burst_aware: bool,
    fast_mean: f64,
    fast_variance: f64,
    slow_mean: f64,
    slow_variance: f64,
    delivery_pressure: f64,
}

impl AdaptiveBuffer {
    pub fn new(burst_aware: bool) -> Self {
        Self {
            burst_aware,
            ..Default::default()
        }
    }

    pub fn burst_aware(&self) -> bool {
        self.burst_aware
    }


    pub fn window(&self) -> i64 {
        self.window
    }

    /// Update with the latest measured demand rate and return the damped window.
    ///
    /// `limit` is the storage/scheduler ceiling for this reader.
    pub fn observe(&mut self, bytes_per_second: f64, limit: i64) -> i64 {
        self.observe_with_horizon(bytes_per_second, limit, 8.0)
    }

    /// One observation per completed sampling interval, not per read call.
    /// Indexed bitrate is only an estimate; a slow read is a starvation signal,
    /// even when measured reader throughput falls below media demand.
    pub fn observe_playback(&mut self, reader_rate: f64, media_rate: Option<f64>,
        delivery_rate: Option<f64>, wait_fraction: f64, limit: i64) -> i64 {
        let measured = if reader_rate.is_finite() { reader_rate.max(0.0) } else { 0.0 };
        let media = media_rate.filter(|r| r.is_finite() && *r > 0.0);
        let demand = media.map_or(measured, |r| measured.clamp(r, r * 2.0));
        let wait = if wait_fraction.is_finite() { wait_fraction.clamp(0.0, 1.0) } else { 0.0 };
        // A quiet network can mean the cache is already full. Only count a
        // delivery deficit when the actual reader also experiences waits.
        let deficit = if wait > 0.05 && demand > 0.0 {
            delivery_rate.filter(|r| r.is_finite() && *r >= 0.0)
                .map_or(0.0, |r| (1.0 - r / demand).clamp(0.0, 1.0))
        } else { 0.0 };
        let signal = (wait * 2.0).max(deficit);
        self.delivery_pressure = if signal > self.delivery_pressure { signal.min(1.0) }
            else { 0.85 * self.delivery_pressure + 0.15 * signal };
        let horizon = 8.0 + 12.0 * self.delivery_pressure;
        let old = self.window;
        let next = self.observe_with_horizon(demand, limit, horizon);
        // During starvation do not shrink simply because reads are slow.
        if self.delivery_pressure > 0.20 && old > next {
            self.window = old.min(limit.max(0));
        }
        self.window
    }

    pub fn delivery_pressure(&self) -> f64 { self.delivery_pressure }

    fn observe_with_horizon(&mut self, bytes_per_second: f64, limit: i64, horizon: f64) -> i64 {
        let bytes_per_second = if bytes_per_second.is_finite() { bytes_per_second.clamp(0.0, (128 << 20) as f64) } else { 0.0 };
        let limit = limit.max(0);
        if self.mean == 0.0 {
            self.mean = bytes_per_second;
        } else {
            let delta = bytes_per_second - self.mean;
            self.mean += 0.2 * delta;
            self.variance = 0.8 * (self.variance + 0.2 * delta * delta);
        }
        // Demand horizon plus a variability margin.
        let mut forecast = self.mean + 2.0 * self.variance.sqrt();
        if self.burst_aware {
            update_ewma(
                &mut self.fast_mean,
                &mut self.fast_variance,
                bytes_per_second,
                0.5,
            );
            update_ewma(
                &mut self.slow_mean,
                &mut self.slow_variance,
                bytes_per_second,
                0.05,
            );
            forecast = forecast
                .max(self.fast_mean + 2.0 * self.fast_variance.sqrt())
                .max(self.slow_mean + 2.0 * self.slow_variance.sqrt());
        }
        let mut target = ((horizon * forecast).min(limit as f64)) as i64;
        target = target.max(ADAPTIVE_BUFFER_MIN_BYTES);
        if self.window <= 0 {
            self.window = target;
        }
        let step = (self.window / 4).max(1);
        if target > self.window + self.window / 10 {
            self.window = target.min(self.window + step);
        } else if target < self.window - self.window / 10 {
            self.window = target.max(self.window - step);
        }
        self.window = self.window.max(ADAPTIVE_BUFFER_MIN_BYTES).min(limit);
        self.window
    }
}

fn update_ewma(mean: &mut f64, variance: &mut f64, sample: f64, weight: f64) {
    if *mean == 0.0 {
        *mean = sample;
        return;
    }
    let delta = sample - *mean;
    *mean += weight * delta;
    *variance = (1.0 - weight) * (*variance + weight * delta * delta);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn run_pattern(burst: bool, pattern: &[f64], settle: bool) -> i64 {
        let mut c = AdaptiveBuffer::new(burst);
        let limit = 64 << 20;
        let mut count = 20;
        if settle {
            count += 20;
        }
        let mut window = 0;
        for sample in 0..count {
            let mut rate = pattern[sample % pattern.len()];
            if settle && sample >= 20 {
                rate = (1 << 20) as f64;
            }
            window = c.observe(rate, limit);
        }
        window
    }

    #[test]
    fn test_adaptive_buffer_adds_headroom_for_variable_demand() {
        let variable = [256.0 * 1024.0, 1792.0 * 1024.0];
        // Plain: fixed 26 MiB-ish floor without adaptation — use a controller
        // that never saw variance by feeding only the mean of the pattern.
        let mut plain = AdaptiveBuffer::new(false);
        let mean = (variable[0] + variable[1]) / 2.0;
        let mut plain_w = 0;
        for _ in 0..20 {
            plain_w = plain.observe(mean, 64 << 20);
        }
        let adaptive = run_pattern(false, &variable, false);
        assert!(
            adaptive > plain_w,
            "variable demand needs extra look-ahead: adaptive={adaptive} plain={plain_w}"
        );
        let settled = run_pattern(false, &variable, true);
        assert!(
            settled < adaptive,
            "stable demand should release extra headroom: stable={settled} variable={adaptive}"
        );
    }

    #[test]
    fn test_burst_aware_buffer_retains_headroom_across_longer_bursts() {
        let pattern = [256.0 * 1024.0, 1792.0 * 1024.0];
        let adaptive = run_pattern(false, &pattern, true);
        let burst = run_pattern(true, &pattern, true);
        assert!(
            burst > adaptive,
            "longer burst history needs headroom: burst={burst} adaptive={adaptive}"
        );
    }

    #[test]
    fn playback_pressure_increases_headroom_and_decays_when_reads_recover() {
        let mib = (1 << 20) as f64;
        let limit = 64 << 20;
        let mut normal = AdaptiveBuffer::new(false);
        let mut slow = AdaptiveBuffer::new(false);
        for _ in 0..20 {
            normal.observe_playback(2.0*mib, Some(2.0*mib), Some(5.0*mib), 0.0, limit);
            slow.observe_playback(mib, Some(2.0*mib), Some(mib), 0.5, limit);
        }
        assert!(slow.window() > normal.window());
        assert!(slow.delivery_pressure() > 0.2);
        for _ in 0..40 {
            slow.observe_playback(2.0*mib, Some(2.0*mib), Some(0.0), 0.0, limit);
        }
        assert!(slow.delivery_pressure() < 0.05);
        assert!(slow.window() <= normal.window() + normal.window() / 8);
    }

    #[test]
    fn pressure_does_not_override_budget_and_idle_network_is_not_starvation() {
        let mut c = AdaptiveBuffer::new(false);
        let rate = (8 << 20) as f64;
        c.observe_playback(rate, Some(rate), Some(0.0), 0.0, 64 << 20);
        assert_eq!(c.delivery_pressure(), 0.0);
        c.observe_playback(rate / 2.0, Some(rate), Some(0.0), 1.0, 4 << 20);
        assert!(c.window() <= 4 << 20);
        assert_eq!(c.observe_playback(f64::NAN, None, None, f64::NAN, 0), 0);
    }
}
