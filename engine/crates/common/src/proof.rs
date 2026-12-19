//! How a hub proves who it is.
//!
//! A PIN is worth nothing to a stranger only if it never reaches one. So before
//! a rider phone sends it, the hub signs a random number and its own address
//! with the private key of its phone. The address is part of the message, so
//! nobody can pass the question on to the real hub and use its answer.

use ring::digest::{SHA256, digest};
use ring::rand::{SecureRandom, SystemRandom};
use ring::signature::{
    ECDSA_P256_SHA256_ASN1, ECDSA_P256_SHA256_ASN1_SIGNING, EcdsaKeyPair, KeyPair,
    UnparsedPublicKey,
};

use crate::model::HubIdentity;

pub struct Signer {
    key: EcdsaKeyPair,
    random: SystemRandom,
}

impl Signer {
    /// Takes the private key of the client certificate. `None` when it is not a
    /// P-256 key.
    pub fn new(private_key_der: &[u8]) -> Option<Self> {
        let random = SystemRandom::new();
        let algorithm = &ECDSA_P256_SHA256_ASN1_SIGNING;
        let key = EcdsaKeyPair::from_pkcs8(algorithm, private_key_der, &random).ok()?;
        Some(Self { key, random })
    }

    pub fn id(&self) -> String {
        id_of(self.key.public_key().as_ref())
    }

    pub fn prove(&self, url: &str, nonce: &str) -> Option<HubIdentity> {
        let proof = self.key.sign(&self.random, &message(url, nonce)).ok()?;
        Some(HubIdentity {
            key: hex(self.key.public_key().as_ref()),
            proof: hex(proof.as_ref()),
        })
    }
}

/// Checks the answer to `nonce` from the hub at `url`. Returns the id of the
/// hub, which stays the same as long as its phone keeps the app.
pub fn verify(identity: &HubIdentity, url: &str, nonce: &str) -> Option<String> {
    let key = unhex(&identity.key)?;
    let proof = unhex(&identity.proof)?;
    UnparsedPublicKey::new(&ECDSA_P256_SHA256_ASN1, &key)
        .verify(&message(url, nonce), &proof)
        .ok()?;
    Some(id_of(&key))
}

fn id_of(key: &[u8]) -> String {
    hex(digest(&SHA256, key).as_ref())
}

/// 128 random bits as text.
pub fn new_nonce() -> String {
    let mut bytes = [0; 16];
    SystemRandom::new()
        .fill(&mut bytes)
        .expect("the system has random numbers");
    hex(&bytes)
}

fn message(url: &str, nonce: &str) -> Vec<u8> {
    format!("wifivc-hub-v1\n{url}\n{nonce}").into_bytes()
}

pub fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

fn unhex(text: &str) -> Option<Vec<u8>> {
    let (pairs, rest) = text.as_bytes().as_chunks::<2>();
    let digit = |b: u8| char::from(b).to_digit(16).map(|d| d as u8);
    let byte = |pair: &[u8; 2]| Some(digit(pair[0])? << 4 | digit(pair[1])?);
    if !rest.is_empty() {
        return None;
    }
    pairs.iter().map(byte).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    const URL: &str = "http://192.168.8.23:8080";

    fn signer() -> Signer {
        let algorithm = &ECDSA_P256_SHA256_ASN1_SIGNING;
        let key = EcdsaKeyPair::generate_pkcs8(algorithm, &SystemRandom::new()).unwrap();
        Signer::new(key.as_ref()).unwrap()
    }

    #[test]
    fn only_the_real_hub_at_the_right_address_counts() {
        let (jacob, eve) = (signer(), signer());
        let nonce = new_nonce();
        let answer = jacob.prove(URL, &nonce).unwrap();
        let id = verify(&answer, URL, &nonce).unwrap();
        assert_eq!(id, jacob.id());
        let again = jacob.prove("http://10.0.0.1:8081", "7").unwrap();
        assert_eq!(
            verify(&again, "http://10.0.0.1:8081", "7"),
            Some(id.clone())
        );

        // Passed on by another hub, or recorded earlier.
        assert_eq!(verify(&answer, "http://192.168.8.66:8080", &nonce), None);
        assert_eq!(verify(&answer, URL, &new_nonce()), None);

        let mut mixed = eve.prove(URL, &nonce).unwrap();
        assert_ne!(verify(&mixed, URL, &nonce), Some(id));
        mixed.key = answer.key;
        assert_eq!(verify(&mixed, URL, &nonce), None);
        for odd in ["", "0", "zz", "04"] {
            mixed.key = odd.into();
            assert_eq!(verify(&mixed, URL, &nonce), None, "{odd}");
        }
    }
}
