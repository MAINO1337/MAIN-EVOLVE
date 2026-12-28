#!/usr/bin/env python3
import unittest
from shizuku_manager_ui import _bounds_center, find_click_point, find_package_switch_state


class ShizukuManagerUiTests(unittest.TestCase):
    def test_clicks_clickable_parent_of_exact_package_label(self):
        xml = '''<hierarchy><node clickable="true" bounds="[10,20][210,120]"><node text="com.maino.evolve" visible-to-user="true" bounds="[20,30][200,100]"/></node></hierarchy>'''
        self.assertEqual((110, 70), find_click_point(xml, "com.maino.evolve"))

    def test_uses_exact_label_not_substring(self):
        xml = '''<hierarchy><node text="not.com.maino.evolve" clickable="true" bounds="[0,0][100,100]"/></hierarchy>'''
        self.assertIsNone(find_click_point(xml, "com.maino.evolve"))

    def test_uses_content_description_when_text_is_absent(self):
        xml = '''<hierarchy><node content-desc="Tap to manage authorized apps" clickable="true" bounds="[0,0][200,80]"/></hierarchy>'''
        self.assertEqual((100, 40), find_click_point(xml, "Tap to manage authorized apps"))

    def test_ignores_invisible_nodes(self):
        xml = '''<hierarchy><node text="com.maino.evolve" visible-to-user="false" clickable="true" bounds="[0,0][100,100]"/></hierarchy>'''
        self.assertIsNone(find_click_point(xml, "com.maino.evolve"))

    def test_reads_exact_package_switch_as_granted(self):
        xml = '''<hierarchy><node class="android.widget.LinearLayout"><node text="com.maino.evolve"/><node class="android.widget.Switch" checked="true"/></node></hierarchy>'''
        self.assertIs(find_package_switch_state(xml, "com.maino.evolve"), True)

    def test_reads_exact_package_switch_as_revoked(self):
        xml = '''<hierarchy><node class="android.widget.LinearLayout"><node text="com.maino.evolve"/><node class="android.widget.Switch" checked="false"/></node></hierarchy>'''
        self.assertIs(find_package_switch_state(xml, "com.maino.evolve"), False)

    def test_does_not_confuse_neighbor_package_switch(self):
        xml = '''<hierarchy><node class="android.widget.LinearLayout"><node text="com.other.app"/><node class="android.widget.Switch" checked="true"/></node><node class="android.widget.LinearLayout"><node text="com.maino.evolve"/><node class="android.widget.Switch" checked="false"/></node></hierarchy>'''
        self.assertIs(find_package_switch_state(xml, "com.maino.evolve"), False)

    def test_returns_none_when_package_switch_is_missing(self):
        xml = '''<hierarchy><node class="android.widget.LinearLayout"><node text="com.maino.evolve"/></node></hierarchy>'''
        self.assertIsNone(find_package_switch_state(xml, "com.maino.evolve"))

    def test_rejects_invalid_or_empty_bounds(self):
        self.assertIsNone(_bounds_center("not-bounds"))
        self.assertIsNone(_bounds_center("[4,4][4,9]"))


if __name__ == "__main__":
    unittest.main(verbosity=2)
