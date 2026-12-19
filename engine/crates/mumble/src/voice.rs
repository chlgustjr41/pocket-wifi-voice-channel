//! Voice packets in the classic format that every server version understands.

use crate::varint;

const TYPE_PING: u8 = 1;
const TYPE_OPUS: u8 = 4;
const TERMINATOR: u64 = 0x2000;
/// The voice target that a server sends back to the speaker and to nobody else.
const LOOPBACK: u8 = 0x1f;

/// One Opus packet from another user.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct IncomingVoice {
    pub session: u32,
    /// Counts 10 ms steps.
    pub sequence: u64,
    pub opus: Vec<u8>,
    /// Set on the last packet before the user stops talking.
    pub terminator: bool,
}

#[derive(Debug, PartialEq, Eq)]
pub enum Incoming {
    Ping(u64),
    Voice(IncomingVoice),
}

pub fn encode_ping(timestamp: u64) -> Vec<u8> {
    let mut out = vec![TYPE_PING << 5];
    varint::write(&mut out, timestamp);
    out
}

/// Voice without any sound that nobody else gets.
pub fn encode_loopback() -> Vec<u8> {
    let mut out = encode_voice(0, &[], true);
    out[0] |= LOOPBACK;
    out
}

pub fn encode_voice(sequence: u64, opus: &[u8], terminator: bool) -> Vec<u8> {
    let mut out = Vec::with_capacity(opus.len() + 12);
    out.push(TYPE_OPUS << 5);
    varint::write(&mut out, sequence);
    varint::write(
        &mut out,
        opus.len() as u64 | if terminator { TERMINATOR } else { 0 },
    );
    out.extend_from_slice(opus);
    out
}

/// Returns `None` for damaged packets and for codecs other than Opus.
pub fn decode(mut data: &[u8]) -> Option<Incoming> {
    let (first, rest) = data.split_first()?;
    data = rest;
    match first >> 5 {
        TYPE_PING => varint::read(&mut data).map(Incoming::Ping),
        TYPE_OPUS => {
            let session = u32::try_from(varint::read(&mut data)?).ok()?;
            let sequence = varint::read(&mut data)?;
            let header = varint::read(&mut data)?;
            let opus = data.get(..(header & (TERMINATOR - 1)) as usize)?.to_vec();
            Some(Incoming::Voice(IncomingVoice {
                session,
                sequence,
                opus,
                terminator: header & TERMINATOR != 0,
            }))
        }
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// What a server does: put the session id behind the first byte.
    fn forward(packet: &[u8], session: u32) -> Vec<u8> {
        let mut out = vec![packet[0]];
        varint::write(&mut out, u64::from(session));
        out.extend_from_slice(&packet[1..]);
        out
    }

    #[test]
    fn voice_round_trip() {
        let packet = forward(&encode_voice(1234, &[7; 300], true), 42);
        let Some(Incoming::Voice(v)) = decode(&packet) else {
            panic!("not voice")
        };
        assert_eq!((v.session, v.sequence, v.terminator), (42, 1234, true));
        assert_eq!(v.opus, [7; 300]);
    }

    #[test]
    fn trailing_position_data_is_ignored() {
        let mut packet = forward(&encode_voice(2, &[1, 2, 3], false), 1);
        packet.extend([0; 12]);
        let Some(Incoming::Voice(v)) = decode(&packet) else {
            panic!("not voice")
        };
        assert_eq!(v.opus, [1, 2, 3]);
    }

    #[test]
    fn damaged_packets_are_refused() {
        assert_eq!(decode(&[]), None);
        assert_eq!(decode(&[TYPE_OPUS << 5, 1, 2, 50, 1]), None);
        assert_eq!(decode(&[0, 1, 2, 3]), None);
        assert_eq!(decode(&encode_ping(99)), Some(Incoming::Ping(99)));
        assert_eq!(encode_loopback()[0], 0x9f);
    }
}
