//! Files with a header: magic, format version, payload length, payload checksum. Everything is
//! little-endian.

use std::fs::{self, File};
use std::io::{self, Read, Write};
use std::path::Path;

use crate::bytes::Reader;
use crate::checksum::checksum;
use crate::error::{IndexError, Result};

const HEADER_LEN: usize = 24;

pub(crate) struct Format {
    pub magic: [u8; 4],
    pub version: u32,
}

impl Format {
    /// Replaces the file at `path`. If this fails, the old file is still complete.
    pub fn save(&self, path: &Path, payload: &[u8]) -> Result<()> {
        let temp = path.with_extension("tmp");
        let write = || -> io::Result<()> {
            let mut file = File::create(&temp)?;
            file.write_all(&self.header(payload))?;
            file.write_all(payload)?;
            file.sync_all()?;
            fs::rename(&temp, path)
        };
        write().map_err(|source| {
            let _ = fs::remove_file(&temp);
            let op = "write data file";
            IndexError::Io { op, source }
        })
    }

    /// Returns the whole file, or `None` if there is none.
    pub fn read(path: &Path) -> Result<Option<Vec<u8>>> {
        let mut data = Vec::new();
        match File::open(path).and_then(|mut file| file.read_to_end(&mut data)) {
            Ok(_) => Ok(Some(data)),
            Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(None),
            Err(source) => Err(IndexError::Io {
                op: "read data file",
                source,
            }),
        }
    }

    /// Returns the payload if the file is complete and has not changed since it was written.
    pub fn payload<'a>(&self, data: &'a [u8]) -> Result<&'a [u8]> {
        let truncated = IndexError::Corrupt("truncated header");
        let (header, payload) = data.split_at_checked(HEADER_LEN).ok_or(truncated)?;
        let mut header = Reader::new(header);
        if header.take(self.magic.len()) != Some(&self.magic) {
            return Err(IndexError::Corrupt("wrong magic"));
        }
        let version = header.u32().unwrap_or_default();
        if version != self.version {
            return Err(IndexError::UnsupportedVersion(version));
        }
        if header.u64() != Some(payload.len() as u64) {
            return Err(IndexError::Corrupt("wrong length"));
        }
        if header.u64() != Some(checksum(payload)) {
            return Err(IndexError::Corrupt("wrong checksum"));
        }
        Ok(payload)
    }

    fn header(&self, payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(HEADER_LEN);
        out.extend(self.magic);
        out.extend(self.version.to_le_bytes());
        out.extend((payload.len() as u64).to_le_bytes());
        out.extend(checksum(payload).to_le_bytes());
        out
    }

    #[cfg(test)]
    pub fn file(&self, payload: &[u8]) -> Vec<u8> {
        [&self.header(payload), payload].concat()
    }
}

pub(crate) fn put_len(out: &mut Vec<u8>, len: usize) -> Result<()> {
    let len = u32::try_from(len).map_err(|_| IndexError::TooMany("entries"))?;
    out.extend(len.to_le_bytes());
    Ok(())
}

pub(crate) fn put_str(out: &mut Vec<u8>, value: &str) -> Result<()> {
    let len = u16::try_from(value.len()).map_err(|_| IndexError::TooMany("path bytes"))?;
    out.extend(len.to_le_bytes());
    out.extend(value.as_bytes());
    Ok(())
}
