//! Sort keys for names, so that `IMG_2` comes before `IMG_10`.

/// Keys compare bytewise. Digit runs become `'0'`, their length without leading zeros, and the
/// digits. Letters are lowercased.
#[derive(Default)]
pub(crate) struct NameKeys {
    bytes: Vec<u8>,
    ends: Vec<usize>,
}

impl NameKeys {
    pub fn push(&mut self, name: &str) {
        let mut rest = name;
        while let Some(first) = rest.chars().next() {
            if first.is_ascii_digit() {
                let end = rest
                    .find(|c: char| !c.is_ascii_digit())
                    .unwrap_or(rest.len());
                let digits = rest[..end].trim_start_matches('0');
                self.bytes.push(b'0');
                // Android file names are at most 255 bytes long.
                self.bytes.push(digits.len().min(255) as u8);
                self.bytes.extend(digits.as_bytes());
                rest = &rest[end..];
            } else {
                if first.is_ascii() {
                    self.bytes.push(first.to_ascii_lowercase() as u8);
                } else {
                    let mut buffer = [0; 4];
                    for lower in first.to_lowercase() {
                        self.bytes.extend(lower.encode_utf8(&mut buffer).as_bytes());
                    }
                }
                rest = &rest[first.len_utf8()..];
            }
        }
        self.ends.push(self.bytes.len());
    }

    pub fn get(&self, at: usize) -> &[u8] {
        let start = if at == 0 { 0 } else { self.ends[at - 1] };
        &self.bytes[start..self.ends[at]]
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn numbers_sort_by_value() {
        let sorted = [
            "",
            "-1.jpg",
            "2.jpg",
            "10.jpg",
            "a.jpg",
            "B.jpg",
            "IMG_2",
            "img_002b",
            "IMG_10",
            "IMG_10_1",
            "IMG_10_12",
            "É.jpg",
            "写真1",
            "写真12",
        ];
        let mut keys = NameKeys::default();
        sorted.iter().for_each(|name| keys.push(name));
        for (at, name) in sorted.iter().enumerate().skip(1) {
            assert!(keys.get(at - 1) < keys.get(at), "{name}");
        }
    }
}
