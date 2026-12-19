//! The files that live on the router. They are part of the app.

use ring::digest;

pub struct File {
    pub path: &'static str,
    pub content: &'static str,
    /// Writes standard input to the file, all or nothing.
    pub install: &'static str,
}

macro_rules! file {
    ($folder:literal, $name:literal, $source:literal) => {
        File {
            path: concat!($folder, "/", $name),
            content: include_str!(concat!("../../../../router/", $source)),
            install: concat!(
                "mkdir -p ",
                $folder,
                " && cat > ",
                $folder,
                "/",
                $name,
                ".new && chmod 755 ",
                $folder,
                "/",
                $name,
                ".new && mv ",
                $folder,
                "/",
                $name,
                ".new ",
                $folder,
                "/",
                $name
            ),
        }
    };
}

pub const FILES: [File; 4] = [
    file!("/usr/bin", "wifivc", "wifivc"),
    file!("/etc/init.d", "wifivc", "init"),
    file!("/etc/hotplug.d/iface", "90-wifivc", "hotplug"),
    file!("/www-wifivc/cgi-bin", "portal", "portal"),
];

/// Lists what the router has, for [`compare`].
pub const CHECK: &str = "sha256sum /usr/bin/wifivc /etc/init.d/wifivc /etc/hotplug.d/iface/90-wifivc /www-wifivc/cgi-bin/portal 2>/dev/null; true";

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Installed {
    Nothing,
    /// From another version of the app, or somebody changed them.
    Different,
    Same,
}

pub fn compare(listing: &str) -> Installed {
    let has = |file: &File| {
        let hash = digest::digest(&digest::SHA256, file.content.as_bytes());
        let hash: String = hash.as_ref().iter().map(|b| format!("{b:02x}")).collect();
        listing.lines().any(|line| {
            line.split_once(' ')
                .is_some_and(|(sum, path)| sum == hash && path.trim() == file.path)
        })
    };
    if FILES.iter().all(has) {
        Installed::Same
    } else if listing.contains(FILES[0].path) {
        Installed::Different
    } else {
        Installed::Nothing
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_shell_can_read_every_file() {
        for file in &FILES {
            assert!(file.content.starts_with("#!/bin/sh"), "{}", file.path);
            assert!(
                !file.content.contains('\r'),
                "{} has Windows lines",
                file.path
            );
            assert!(CHECK.contains(file.path), "{}", file.path);
        }
    }

    #[test]
    fn old_files_are_noticed() {
        assert_eq!(compare(""), Installed::Nothing);
        assert_eq!(compare("00ff  /usr/bin/wifivc\n"), Installed::Different);
    }
}
