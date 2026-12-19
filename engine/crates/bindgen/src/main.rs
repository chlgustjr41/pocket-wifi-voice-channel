//! Writes the Kotlin side of the engine. The Gradle build runs it.

fn main() {
    uniffi::uniffi_bindgen_main();
}
