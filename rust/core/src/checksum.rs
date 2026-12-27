const PRIME: u64 = 0x0000_0100_0000_01b3;

/// Detects any change inside a single 8-byte word, and practically all others.
pub(crate) struct Checksum {
    hash: u64,
    tail: [u8; 8],
    len: u64,
}

impl Checksum {
    pub fn new() -> Self {
        Self {
            hash: 0xcbf2_9ce4_8422_2325,
            tail: [0; 8],
            len: 0,
        }
    }

    /// Every part except the last must be a multiple of 8 bytes long.
    pub fn update(&mut self, data: &[u8]) {
        debug_assert!(self.len.is_multiple_of(8));
        let (words, rest) = data.as_chunks::<8>();
        self.hash = words
            .iter()
            .fold(self.hash, |hash, word| mix(hash, u64::from_le_bytes(*word)));
        self.tail[..rest.len()].copy_from_slice(rest);
        self.len += data.len() as u64;
    }

    pub fn finish(self) -> u64 {
        mix(mix(self.hash, u64::from_le_bytes(self.tail)), self.len)
    }
}

pub(crate) fn checksum(data: &[u8]) -> u64 {
    let mut sum = Checksum::new();
    sum.update(data);
    sum.finish()
}

fn mix(hash: u64, word: u64) -> u64 {
    (hash ^ word).wrapping_mul(PRIME).rotate_left(29)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parts_give_the_same_result_as_the_whole() {
        let data: Vec<u8> = (0..1003u32).map(|value| (value * 7) as u8).collect();
        let mut sum = Checksum::new();
        for part in data.chunks(64) {
            sum.update(part);
        }
        assert_eq!(sum.finish(), checksum(&data));
        assert_ne!(checksum(&data), checksum(&data[..1002]));
        assert_ne!(checksum(b""), checksum(&[0; 8]));
    }
}
