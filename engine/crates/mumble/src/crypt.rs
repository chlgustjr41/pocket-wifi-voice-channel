//! OCB2-AES128 as used by Mumble for voice packets over UDP.
//!
//! Every packet starts with four bytes: the low byte of the nonce and the first
//! three bytes of the authentication tag.

use aes::Aes128;
use aes::cipher::{BlockDecrypt, BlockEncrypt, KeyInit};

const BLOCK: usize = 16;
const HEADER: usize = 4;
/// Packets later than this many places are dropped.
const MAX_LATE: i8 = -30;

/// Both directions of the voice encryption of one connection.
pub struct CryptState {
    cipher: Aes128,
    /// Nonces are little endian counters on the wire.
    encrypt_nonce: u128,
    decrypt_nonce: u128,
    /// Second nonce byte of the last packet seen for each low nonce byte.
    history: [u8; 256],
    pub good: u32,
    pub late: u32,
    pub lost: u32,
}

#[derive(Debug, PartialEq, Eq, Clone, Copy)]
pub enum DecryptError {
    TooShort,
    Repeated,
    TooLate,
    BadTag,
}

impl CryptState {
    pub fn new(key: &[u8; BLOCK], encrypt_nonce: [u8; BLOCK], decrypt_nonce: [u8; BLOCK]) -> Self {
        Self {
            cipher: Aes128::new(key.into()),
            encrypt_nonce: u128::from_le_bytes(encrypt_nonce),
            decrypt_nonce: u128::from_le_bytes(decrypt_nonce),
            history: [0; 256],
            good: 0,
            late: 0,
            lost: 0,
        }
    }

    pub fn encrypt_nonce(&self) -> [u8; BLOCK] {
        self.encrypt_nonce.to_le_bytes()
    }

    pub fn set_decrypt_nonce(&mut self, nonce: [u8; BLOCK]) {
        self.decrypt_nonce = u128::from_le_bytes(nonce);
    }

    pub fn encrypt(&mut self, plain: &[u8]) -> Vec<u8> {
        self.encrypt_nonce = self.encrypt_nonce.wrapping_add(1);
        let nonce = self.encrypt_nonce.to_le_bytes();
        let mut out = vec![0; HEADER + plain.len()];
        out[HEADER..].copy_from_slice(plain);
        let tag = self.ocb_encrypt(&nonce, &mut out[HEADER..]);
        out[0] = nonce[0];
        out[1..HEADER].copy_from_slice(&tag[..3]);
        out
    }

    pub fn decrypt(&mut self, packet: &[u8]) -> Result<Vec<u8>, DecryptError> {
        let (header, body) = packet
            .split_at_checked(HEADER)
            .ok_or(DecryptError::TooShort)?;
        let low = header[0];
        let saved = self.decrypt_nonce;

        // Distance from the next expected packet, within half a byte of range.
        let diff = low.wrapping_sub(saved as u8) as i8;
        let nonce = saved.wrapping_add_signed(i128::from(diff));
        let is_late = diff <= 0;
        if is_late {
            if diff <= MAX_LATE {
                return Err(DecryptError::TooLate);
            }
            if self.history[low as usize] == (nonce >> 8) as u8 {
                return Err(DecryptError::Repeated);
            }
        }

        let mut plain = body.to_vec();
        let (tag, genuine) = self.ocb_decrypt(&nonce.to_le_bytes(), &mut plain);
        // Compare without an early exit, so timing says nothing about the tag.
        let difference = tag[..3]
            .iter()
            .zip(&header[1..])
            .fold(0, |acc, (a, b)| acc | (a ^ b));
        if difference != 0 || !genuine {
            return Err(DecryptError::BadTag);
        }

        self.history[low as usize] = (nonce >> 8) as u8;
        self.good += 1;
        if is_late {
            self.late += 1;
            self.lost = self.lost.saturating_sub(1);
        } else {
            self.decrypt_nonce = nonce;
            self.lost += u32::from(diff.unsigned_abs()) - 1;
        }
        Ok(plain)
    }

    fn ocb_encrypt(&self, nonce: &[u8; BLOCK], buf: &mut [u8]) -> [u8; BLOCK] {
        let mut delta = self.aes_encrypt(u128::from_be_bytes(*nonce));
        let mut checksum = 0u128;
        let full = full_blocks(buf.len());
        let (blocks, last) = buf.split_at_mut(full);
        let count = blocks.len() / BLOCK;
        for (i, chunk) in blocks.as_chunks_mut::<BLOCK>().0.iter_mut().enumerate() {
            delta = double(delta);
            let mut plain = block(chunk);
            // Mumble's defence against the 2018 attack on OCB2 (eprint 2019/311):
            // when the block before the last one is all zero except its last
            // byte, flip one bit. The change is inaudible.
            if i + 1 == count && plain >> 8 == 0 {
                plain ^= 1 << 120;
            }
            checksum ^= plain;
            chunk.copy_from_slice(&(self.aes_encrypt(plain ^ delta) ^ delta).to_be_bytes());
        }
        delta = double(delta);
        let pad = self.aes_encrypt(delta ^ (last.len() as u128 * 8));
        let mut padded = pad.to_be_bytes();
        padded[..last.len()].copy_from_slice(last);
        let plain = u128::from_be_bytes(padded);
        checksum ^= plain;
        let cipher = (plain ^ pad).to_be_bytes();
        let len = last.len();
        last.copy_from_slice(&cipher[..len]);
        self.aes_encrypt(delta ^ double(delta) ^ checksum)
            .to_be_bytes()
    }

    /// Returns the tag, and false when the packet looks like a forgery.
    fn ocb_decrypt(&self, nonce: &[u8; BLOCK], buf: &mut [u8]) -> ([u8; BLOCK], bool) {
        let mut delta = self.aes_encrypt(u128::from_be_bytes(*nonce));
        let mut checksum = 0u128;
        let full = full_blocks(buf.len());
        let (blocks, last) = buf.split_at_mut(full);
        for chunk in blocks.as_chunks_mut::<BLOCK>().0 {
            delta = double(delta);
            let plain = self.aes_decrypt(block(chunk) ^ delta) ^ delta;
            checksum ^= plain;
            chunk.copy_from_slice(&plain.to_be_bytes());
        }
        delta = double(delta);
        let pad = self.aes_encrypt(delta ^ (last.len() as u128 * 8));
        let mut padded = [0; BLOCK];
        padded[..last.len()].copy_from_slice(last);
        let plain = u128::from_be_bytes(padded) ^ pad;
        checksum ^= plain;
        let len = last.len();
        last.copy_from_slice(&plain.to_be_bytes()[..len]);
        // The receiving half of the defence (eprint 2019/311, section 9): in a
        // forged packet the last block equals the offset except for the length.
        let genuine = (plain ^ delta) >> 8 != 0;
        (
            self.aes_encrypt(delta ^ double(delta) ^ checksum)
                .to_be_bytes(),
            genuine,
        )
    }

    fn aes_encrypt(&self, value: u128) -> u128 {
        let mut b = value.to_be_bytes().into();
        self.cipher.encrypt_block(&mut b);
        u128::from_be_bytes(b.into())
    }

    fn aes_decrypt(&self, value: u128) -> u128 {
        let mut b = value.to_be_bytes().into();
        self.cipher.decrypt_block(&mut b);
        u128::from_be_bytes(b.into())
    }
}

/// OCB2 treats the last block specially, also when it is full.
fn full_blocks(len: usize) -> usize {
    len.saturating_sub(1) / BLOCK * BLOCK
}

fn block(chunk: &[u8]) -> u128 {
    chunk.iter().fold(0, |acc, b| acc << 8 | u128::from(*b))
}

/// Multiplication by two in GF(2^128).
fn double(value: u128) -> u128 {
    (value << 1) ^ ((value >> 127) * 0x87)
}

#[cfg(test)]
mod tests {
    use super::*;

    const KEY: [u8; 16] = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15];

    fn pair() -> (CryptState, CryptState) {
        let (a, b) = ([0x55; 16], [0x77; 16]);
        (CryptState::new(&KEY, a, b), CryptState::new(&KEY, b, a))
    }

    /// Vectors from draft-krovetz-ocb-00, the same ones Mumble tests with.
    #[test]
    fn matches_published_vectors() {
        let state = CryptState::new(&KEY, KEY, KEY);
        assert_eq!(
            state.ocb_encrypt(&KEY, &mut []),
            [
                0xBF, 0x31, 0x08, 0x13, 0x07, 0x73, 0xAD, 0x5E, 0xC7, 0x0E, 0xC6, 0x9E, 0x78, 0x75,
                0xA7, 0xB0
            ]
        );
        let mut buf: Vec<u8> = (0..40).collect();
        let tag = state.ocb_encrypt(&KEY, &mut buf);
        assert_eq!(
            tag,
            [
                0x9D, 0xB0, 0xCD, 0xF8, 0x80, 0xF7, 0x3E, 0x3E, 0x10, 0xD4, 0xEB, 0x32, 0x17, 0x76,
                0x66, 0x88
            ]
        );
        assert_eq!(
            buf,
            [
                0xF7, 0x5D, 0x6B, 0xC8, 0xB4, 0xDC, 0x8D, 0x66, 0xB8, 0x36, 0xA2, 0xB0, 0x8B, 0x32,
                0xA6, 0x36, 0x9F, 0x1C, 0xD3, 0xC5, 0x22, 0x8D, 0x79, 0xFD, 0x6C, 0x26, 0x7F, 0x5F,
                0x6A, 0xA7, 0xB2, 0x31, 0xC7, 0xDF, 0xB9, 0xD5, 0x99, 0x51, 0xAE, 0x9C
            ]
        );
    }

    /// The attack of eprint 2019/311, built the way Mumble's own test does it.
    #[test]
    fn the_published_forgery_is_refused() {
        let mut state = CryptState::new(&KEY, KEY, KEY);
        let nonce = state.encrypt_nonce.wrapping_add(1).to_le_bytes();

        // One block that holds only the bit length of a block, then any block,
        // encrypted without the sender's half of the defence.
        let first = 128u128;
        let second = u128::from_be_bytes([42; 16]);
        let d1 = double(state.aes_encrypt(u128::from_be_bytes(nonce)));
        let c1 = state.aes_encrypt(first ^ d1) ^ d1;
        let c2 = second ^ state.aes_encrypt(double(d1) ^ 128);

        // The attacker changes the first block and knows a matching tag.
        let forged = c1 ^ 128;
        let forged_tag = (second ^ c2).to_be_bytes();
        let mut body = forged.to_be_bytes().to_vec();
        let (tag, genuine) = state.ocb_decrypt(&nonce, &mut body);
        assert_eq!(tag, forged_tag, "the attack itself must be right");
        assert!(!genuine);

        let mut packet = vec![nonce[0], forged_tag[0], forged_tag[1], forged_tag[2]];
        packet.extend(forged.to_be_bytes());
        assert_eq!(state.decrypt(&packet), Err(DecryptError::BadTag));
    }

    #[test]
    fn round_trips_every_length() {
        let (mut tx, mut rx) = pair();
        for len in 0..200usize {
            let plain: Vec<u8> = (0..len).map(|i| i as u8 + 1).collect();
            assert_eq!(rx.decrypt(&tx.encrypt(&plain)), Ok(plain), "length {len}");
        }
        assert_eq!((rx.good, rx.late, rx.lost), (200, 0, 0));
    }

    #[test]
    fn counts_lost_and_late_packets() {
        let (mut tx, mut rx) = pair();
        let packets: Vec<_> = (0..5u8).map(|i| tx.encrypt(&[i; 20])).collect();
        assert!(rx.decrypt(&packets[0]).is_ok());
        assert!(rx.decrypt(&packets[3]).is_ok());
        assert_eq!(rx.lost, 2);
        assert!(rx.decrypt(&packets[1]).is_ok());
        assert_eq!((rx.late, rx.lost), (1, 1));
        assert!(rx.decrypt(&packets[4]).is_ok());
    }

    #[test]
    fn refuses_repeats_and_changes() {
        let (mut tx, mut rx) = pair();
        let packet = tx.encrypt(b"voice");
        assert!(rx.decrypt(&packet).is_ok());
        assert_eq!(rx.decrypt(&packet), Err(DecryptError::Repeated));
        let mut changed = tx.encrypt(b"voice");
        changed[6] ^= 1;
        assert_eq!(rx.decrypt(&changed), Err(DecryptError::BadTag));
        assert_eq!(rx.decrypt(&[1, 2]), Err(DecryptError::TooShort));
        // A bad packet must not move the nonce.
        assert!(rx.decrypt(&tx.encrypt(b"voice")).is_ok());
    }

    #[test]
    fn survives_nonce_wrap() {
        let (mut tx, mut rx) = pair();
        for i in 0..1000u32 {
            assert_eq!(
                rx.decrypt(&tx.encrypt(&i.to_le_bytes())),
                Ok(i.to_le_bytes().to_vec())
            );
        }
    }
}
