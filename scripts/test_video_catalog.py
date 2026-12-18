import copy
import tempfile
import json
from pathlib import Path
import unittest
from video_catalog import validate_video_subjects, load_video_subjects

class VideoCatalogTest(unittest.TestCase):
    def subject(self):
        return [{"subjectNumber": 12, "year": "2026", "units": [{"id": "unit-1", "title": "اسم حر للوحدة", "order": 2,
            "videos": [{"id": "lesson-1", "title": "درس", "durationMs": 10000, "qualities": [
                {"id": "480", "label": "480p", "url": "https://example.org/lesson.mp4", "bytes": 2048, "sha256": "a"*64}]}]}]}]
    def test_free_unit_names_and_video_quality_preserved(self):
        value = self.subject()
        self.assertEqual(validate_video_subjects(value), value)
    def test_excluded_subjects_and_duplicate_video_ids_rejected(self):
        for n in [1,2,3,4,5,14]:
            data = self.subject(); data[0]["subjectNumber"] = n
            with self.assertRaises(ValueError): validate_video_subjects(data)
        data = self.subject(); videos = data[0]["units"][0]["videos"]; videos.append(copy.deepcopy(videos[0]))
        with self.assertRaises(ValueError): validate_video_subjects(data)
    def test_unsafe_or_non_downloadable_sources_rejected(self):
        for url in ["http://example.com/l.mp4", "https://user:secret@example.com/l.mp4", "asset:///videos/demo.mp4", "file:///video.mp4", "https://example.com/index.m3u8"]:
            data = self.subject(); data[0]["units"][0]["videos"][0]["qualities"][0]["url"] = url
            with self.assertRaises(ValueError): validate_video_subjects(data)
    def test_hls_is_stream_only_not_a_false_mp4_download(self):
        data = self.subject(); data[0]["units"][0]["videos"][0]["stream"] = "https://example.com/master.m3u8"
        self.assertEqual(validate_video_subjects(data), data)
    def test_missing_optional_file_does_not_erase_live_metadata(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)/"video.json"
            self.assertIsNone(load_video_subjects(path))
            path.write_text(json.dumps({"videoSubjects": self.subject()}))
            self.assertEqual(load_video_subjects(path), self.subject())
    def test_integrity_fields_required(self):
        for field, value in [("bytes", 0), ("bytes", -1), ("bytes", True), ("sha256", "wrong")]:
            data = self.subject(); data[0]["units"][0]["videos"][0]["qualities"][0][field] = value
            with self.assertRaises(ValueError): validate_video_subjects(data)

if __name__ == '__main__': unittest.main()
