//! Mumble's variable length integers, as used inside voice packets.

/// Appends `value` in the shortest form.
pub fn write(out: &mut Vec<u8>, value: u64) {
    let b = value.to_be_bytes();
    match value {
        0..=0x7f => out.push(b[7]),
        0x80..=0x3fff => out.extend([0x80 | b[6], b[7]]),
        0x4000..=0x1f_ffff => out.extend([0xc0 | b[5], b[6], b[7]]),
        0x20_0000..=0x0fff_ffff => out.extend([0xe0 | b[4], b[5], b[6], b[7]]),
        0x1000_0000..=0xffff_ffff => {
            out.push(0xf0);
            out.extend(&b[4..]);
        }
        _ => {
            out.push(0xf4);
            out.extend(b);
        }
    }
}

/// Reads one integer and moves `input` behind it. Returns `None` on short or
/// negative input; voice packets never carry negative numbers.
pub fn read(input: &mut &[u8]) -> Option<u64> {
    let first = take(input, 1)? as u8;
    match first {
        0x00..=0x7f => Some(u64::from(first)),
        0x80..=0xbf => Some(u64::from(first & 0x3f) << 8 | take(input, 1)?),
        0xc0..=0xdf => Some(u64::from(first & 0x1f) << 16 | take(input, 2)?),
        0xe0..=0xef => Some(u64::from(first & 0x0f) << 24 | take(input, 3)?),
        0xf0..=0xf3 => take(input, 4),
        0xf4..=0xf7 => take(input, 8),
        _ => None,
    }
}

fn take(input: &mut &[u8], count: usize) -> Option<u64> {
    let (head, tail) = input.split_at_checked(count)?;
    *input = tail;
    Some(head.iter().fold(0, |acc, b| acc << 8 | u64::from(*b)))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trips_at_every_length_boundary() {
        for value in [
            0,
            1,
            0x7f,
            0x80,
            0x3fff,
            0x4000,
            0x1f_ffff,
            0x20_0000,
            0x0fff_ffff,
            0x1000_0000,
            0xffff_ffff,
            0x1_0000_0000,
            u64::MAX,
        ] {
            let mut buf = Vec::new();
            write(&mut buf, value);
            let mut input = &buf[..];
            assert_eq!(read(&mut input), Some(value), "value {value:#x}");
            assert!(input.is_empty(), "left over bytes for {value:#x}");
        }
    }

    #[test]
    fn short_input_is_refused() {
        assert_eq!(read(&mut &[][..]), None);
        assert_eq!(read(&mut &[0x80][..]), None);
        assert_eq!(read(&mut &[0xf0, 1, 2][..]), None);
    }
}
