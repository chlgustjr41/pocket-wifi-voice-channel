//! The chat history, kept in memory and on disk.

use std::collections::VecDeque;
use std::path::PathBuf;

use wifivc_common::model::{ChatMessage, ChatPage, ChatSource};
use wifivc_common::store;

const MAX_MESSAGES: usize = 1000;
pub const MAX_PAGE: usize = 100;

pub struct Chat {
    file: PathBuf,
    messages: VecDeque<ChatMessage>,
    unsaved: bool,
}

impl Chat {
    pub fn load(file: PathBuf) -> Self {
        let messages = store::load(&file);
        Self {
            file,
            messages,
            unsaved: false,
        }
    }

    pub fn add(&mut self, at: u64, from: &str, text: String, source: ChatSource) -> ChatMessage {
        let id = self.messages.back().map_or(1, |m| m.id + 1);
        let message = ChatMessage {
            id,
            at,
            from: from.into(),
            text,
            source,
        };
        self.messages.push_back(message.clone());
        if self.messages.len() > MAX_MESSAGES {
            self.messages.pop_front();
        }
        self.unsaved = true;
        message
    }

    /// The newest messages, or those just before the message `before`.
    pub fn page(&self, before: Option<u64>, limit: usize) -> ChatPage {
        let end = self
            .messages
            .partition_point(|m| before.is_none_or(|id| m.id < id));
        let start = end.saturating_sub(limit.clamp(1, MAX_PAGE));
        ChatPage {
            messages: self.messages.range(start..end).cloned().collect(),
            has_more: start > 0,
        }
    }

    /// Where and what to write, if something changed.
    pub fn take_unsaved(&mut self) -> Option<(PathBuf, VecDeque<ChatMessage>)> {
        std::mem::take(&mut self.unsaved).then(|| (self.file.clone(), self.messages.clone()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pages_and_limit() {
        let folder = tempfile::tempdir().unwrap();
        let file = folder.path().join("chat.json");
        let mut chat = Chat::load(file.clone());
        assert_eq!(chat.page(None, 50).messages.len(), 0);
        for i in 0..1010 {
            chat.add(i, "Mina", i.to_string(), ChatSource::Web);
        }
        let last = chat.page(None, 50);
        assert_eq!((last.messages.len(), last.has_more), (50, true));
        assert_eq!(last.messages[49].text, "1009");
        let earlier = chat.page(Some(last.messages[0].id), 50);
        assert_eq!(earlier.messages[49].id + 1, last.messages[0].id);
        let first = chat.page(Some(12), 50);
        assert_eq!(
            (first.messages.len(), first.has_more),
            (1, false),
            "the oldest ten are gone"
        );

        let (path, messages) = chat.take_unsaved().unwrap();
        store::save(&path, &messages).unwrap();
        assert!(chat.take_unsaved().is_none());
        let mut again = Chat::load(file);
        assert_eq!(again.add(0, "x", "new".into(), ChatSource::System).id, 1011);
    }
}
