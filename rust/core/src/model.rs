/// `taken_ms` value for media without a capture date.
pub const NO_DATE: i64 = i64::MIN;

// Broken writers store 0, a default camera clock, or seconds instead of milliseconds.
// All of those land within a few months of 1970.
const EPOCH_GUARD_MS: i64 = 10_000_000_000;
const MIN_DATE_MS: i64 = -2_208_988_800_000; // 1900-01-01
const MAX_DATE_MS: i64 = 4_102_444_800_000; // 2100-01-01

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Kind {
    Photo = 0,
    Video = 1,
    Animation = 2,
}

impl Kind {
    pub fn from_u8(value: u8) -> Option<Self> {
        match value {
            0 => Some(Self::Photo),
            1 => Some(Self::Video),
            2 => Some(Self::Animation),
            _ => None,
        }
    }
}

/// Everything known about one item except its name and folder.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Meta {
    pub id: i64,
    pub taken_ms: i64,
    pub modified_s: i64,
    pub size: u64,
    pub duration_ms: u32,
    pub width: u32,
    pub height: u32,
    /// Bits 0-1 hold the rotation in quarter turns. The rest is reserved.
    pub flags: u16,
    pub kind: Kind,
}

impl Meta {
    /// Date used for sorting and grouping.
    pub fn date_ms(&self) -> i64 {
        date_ms(self.taken_ms, self.modified_s)
    }
}

pub(crate) fn date_ms(taken_ms: i64, modified_s: i64) -> i64 {
    let plausible = (MIN_DATE_MS..MAX_DATE_MS).contains(&taken_ms)
        && !(-EPOCH_GUARD_MS..EPOCH_GUARD_MS).contains(&taken_ms);
    if plausible {
        taken_ms
    } else {
        modified_s
            .saturating_mul(1000)
            .clamp(MIN_DATE_MS, MAX_DATE_MS)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn implausible_dates_fall_back_to_modified() {
        let modified = 1_700_000_000;
        for taken in [NO_DATE, 0, -1, 1_700_000_000, i64::MAX] {
            assert_eq!(date_ms(taken, modified), modified * 1000);
        }
        assert_eq!(date_ms(1_600_000_000_000, modified), 1_600_000_000_000);
        assert_eq!(date_ms(-600_000_000_000, modified), -600_000_000_000);
        assert_eq!(date_ms(NO_DATE, i64::MAX), MAX_DATE_MS);
    }
}
