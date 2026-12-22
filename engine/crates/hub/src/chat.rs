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
        // The time is always above the ids from before a clear. So nobody who has
        // missed the clear takes a new message for an old one.
        let id = self.messages.back().map_or(at.max(1), |m| m.id + 1);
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

    /// Deletes everything. Returns the id of the last message that is gone.
    pub fn clear(&mut self) -> Option<u64> {
        self.remove_first(self.messages.len())
    }

    /// Deletes what is older than the time `at`, like `clear`.
    pub fn remove_before(&mut self, at: u64) -> Option<u64> {
        self.remove_first(self.messages.iter().take_while(|m| m.at < at).count())
    }

    fn remove_first(&mut self, count: usize) -> Option<u64> {
        let last = self.messages.drain(..count).next_back()?;
        self.unsaved = true;
        Some(last.id)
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

    pub fn is_unsaved(&self) -> bool {
        self.unsaved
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
    fn old_messages_go_and_ids_only_grow() {
        let folder = tempfile::tempdir().unwrap();
        let mut chat = Chat::load(folder.path().join("chat.json"));
        assert_eq!((chat.clear(), chat.remove_before(99)), (None, None));
        assert!(chat.take_unsaved().is_none());
        for at in [100, 200, 300] {
            chat.add(at, "Mina", at.to_string(), ChatSource::Web);
        }
        assert_eq!(chat.remove_before(100), None);
        assert_eq!(chat.remove_before(300), Some(101));
        let left = chat.page(None, 50).messages;
        assert_eq!((left.len(), left[0].at), (1, 300));

        assert_eq!(chat.clear(), Some(102));
        assert_eq!(chat.take_unsaved().unwrap().1.len(), 0);
        let next = chat.add(400, "Mina", "new".into(), ChatSource::Web);
        assert!(next.id > 102);
    }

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
