use std::io;

#[derive(Debug, thiserror::Error)]
pub enum IndexError {
    #[error("{op}: {source}")]
    Io {
        op: &'static str,
        #[source]
        source: io::Error,
    },
    #[error("index file is damaged: {0}")]
    Corrupt(&'static str),
    #[error("index file has unsupported version {0}")]
    UnsupportedVersion(u32),
    #[error("invalid media batch: {0}")]
    BadBatch(&'static str),
    #[error("the index changed since these changes were read")]
    Outdated,
    #[error("too many {0}")]
    TooMany(&'static str),
}

pub type Result<T> = std::result::Result<T, IndexError>;
