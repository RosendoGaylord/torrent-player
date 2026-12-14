import sqlite3
import unittest
from pathlib import Path

SCHEMA = Path(__file__).with_name('online_media_v1.sql').read_text()

class OnlineMediaSchemaTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(':memory:')
        self.db.execute('PRAGMA foreign_keys = ON')
        self.db.executescript(SCHEMA)
        self.db.execute("INSERT INTO media_ref(media_key,service,canonical_page,title,kind,updated_at) VALUES ('m','YouTube','https://www.youtube.com/watch?v=abc','Example','VIDEO',1)")
        self.db.execute("INSERT INTO playlist VALUES ('p','My list','LOCAL',NULL,1,1)")
        self.db.execute("INSERT INTO queue_session(session_id,updated_at) VALUES ('q',1)")
        self.db.commit()

    def tearDown(self):
        self.db.close()

    def test_version_and_default_preferences(self):
        self.assertEqual(self.db.execute('PRAGMA user_version').fetchone(), (1,))
        self.assertEqual(self.db.execute('SELECT repeat_mode,shuffle_seed,autoplay_enabled FROM queue_session').fetchone(), ('OFF',None,0))

    def test_duplicates_and_reorder(self):
        with self.db:
            self.db.executemany('INSERT INTO playlist_entry VALUES (?,?,?,?)', [('a','p','m',0),('b','p','m',1)])
            self.db.execute("UPDATE playlist_entry SET sort_order = sort_order + 10 WHERE playlist_id='p'")
            self.db.execute("UPDATE playlist_entry SET sort_order=0 WHERE entry_id='b'")
            self.db.execute("UPDATE playlist_entry SET sort_order=1 WHERE entry_id='a'")
        self.assertEqual(self.db.execute('SELECT entry_id FROM playlist_entry ORDER BY sort_order').fetchall(), [('b',),('a',)])

    def test_atomic_failure(self):
        with self.assertRaises(sqlite3.IntegrityError):
            with self.db:
                self.db.execute("INSERT INTO playlist_entry VALUES ('a','p','m',0)")
                self.db.execute("INSERT INTO playlist_entry VALUES ('b','p','m',0)")
        self.assertEqual(self.db.execute('SELECT count(*) FROM playlist_entry').fetchone(), (0,))

    def test_queue_position_and_cascade(self):
        with self.db:
            self.db.execute("INSERT INTO queue_entry(session_id,entry_id,media_key,sort_order,origin) VALUES ('q','a','m',0,'USER')")
            self.db.execute("INSERT INTO queue_position VALUES ('q','a',1234)")
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("INSERT INTO queue_position VALUES ('missing','a',0)")
        self.db.rollback()
        with self.db:
            self.db.execute("DELETE FROM queue_session WHERE session_id='q'")
        self.assertEqual(self.db.execute('SELECT count(*) FROM queue_position').fetchone(), (0,))
        self.assertEqual(self.db.execute('SELECT count(*) FROM queue_entry').fetchone(), (0,))

    def test_playlist_delete_preserves_media(self):
        with self.db:
            self.db.execute("INSERT INTO playlist_entry VALUES ('a','p','m',0)")
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("DELETE FROM media_ref WHERE media_key='m'")
        self.db.rollback()
        with self.db:
            self.db.execute("DELETE FROM playlist WHERE playlist_id='p'")
        self.assertEqual(self.db.execute('SELECT count(*) FROM playlist_entry').fetchone(), (0,))
        self.assertEqual(self.db.execute('SELECT count(*) FROM media_ref').fetchone(), (1,))

    def test_invalid_values(self):
        for sql in ["UPDATE queue_session SET autoplay_enabled=2", "UPDATE media_ref SET canonical_page='http://example.org'", "UPDATE playlist SET name=''", "INSERT INTO queue_entry(session_id,entry_id,media_key,sort_order,origin) VALUES ('q','a','m',0,'RELATED')"]:
            with self.assertRaises(sqlite3.IntegrityError):
                self.db.execute(sql)
            self.db.rollback()

if __name__ == '__main__':
    unittest.main()
