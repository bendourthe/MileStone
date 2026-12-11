"""Offline offer diagnostics must report structure without leaking captured data."""
import contextlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import inspect_chase_offers as probe


def tile(identity="offer-secret", extra="", body=""):
    return f'<a data-testid="commerce-tile" id="{identity}" {extra}>{body}</a>'


def grid(body):
    return f'<section class="offerTileGridSectionContainer">{body}</section>'


class OfferDiagnosticsTest(unittest.TestCase):
    def test_added_details_and_populated_terms_are_counted_without_text(self):
        html = '<main class="offerDetailPageContainer"><div data-testid="added-to-card-alert">PRIVATE_CANARY</div>'
        html += '<div class="offerDetailsTermsContent"><b>PRIVATE_TERMS</b><br>PRIVATE_VALUE</div></main>'
        result = probe.inspect(html)
        self.assertEqual({"pages": 1, "added_markers": 1, "terms_sections": 1, "nonempty_terms_sections": 1}, result["details"])
        self.assertEqual("not_established", result["source_admission"])
        self.assertNotIn("PRIVATE", json.dumps(result))

    def test_detail_markers_outside_details_or_in_templates_are_ignored(self):
        fragment = '<div data-testid="added-to-card-alert"></div><div class="offerDetailsTermsContent">PRIVATE</div>'
        html = fragment + '<template><main class="offerDetailPageContainer">' + fragment + '</main></template>'
        self.assertEqual({"pages": 0, "added_markers": 0, "terms_sections": 0, "nonempty_terms_sections": 0}, probe.inspect(html)["details"])

    def test_script_style_and_empty_terms_do_not_supply_terms_evidence(self):
        html = '<main class="offerDetailPageContainer"><div class="offerDetailsTermsContent">  <br><script>PRIVATE</script><style>PRIVATE</style></div></main>'
        self.assertEqual(0, probe.inspect(html)["details"]["nonempty_terms_sections"])

    def test_separate_details_pages_keep_counts_and_do_not_infer_binding(self):
        page = '<main class="offerDetailPageContainer"><div class="offerDetailsTermsContent"><span>PRIVATE</span>MORE</div></main>'
        result = probe.inspect(page + page)
        self.assertEqual(2, result["details"]["pages"])
        self.assertEqual(2, result["details"]["nonempty_terms_sections"])
        self.assertEqual(0, result["identity"]["distinct_dom_id_groups"])

    def test_sections_and_repeated_identity_are_counted_without_values(self):
        html = grid(tile("private-alpha") + tile("private-beta"))
        html += '<section class="carouselOfferTileContainer">' + tile("private-alpha") + '</section>'
        result = probe.inspect(html)
        self.assertEqual(2, result["sections"]["grid"]["tiles"])
        self.assertEqual(1, result["sections"]["carousel"]["tiles"])
        self.assertEqual(1, result["identity"]["cross_section_dom_id_matches"])
        encoded = json.dumps(result)
        self.assertNotIn("private-alpha", encoded)
        self.assertNotIn("private-beta", encoded)

    def test_redacted_or_missing_identity_is_not_comparable(self):
        result = probe.inspect(grid(tile("redacted-#") + tile("")))
        self.assertEqual(1, result["identity"]["redacted_dom_ids"])
        self.assertEqual(1, result["identity"]["missing_dom_ids"])
        self.assertEqual(0, result["identity"]["distinct_dom_id_groups"])

    def test_dynamic_sizes_and_reordered_rows_preserve_aggregate_results(self):
        for size in [0, 1, 4, 19]:
            ids = [f"synthetic-{n}" for n in range(size)]
            first = probe.inspect(grid("".join(tile(x) for x in ids)))
            second = probe.inspect(grid("".join(tile(x) for x in reversed(ids))))
            self.assertEqual(size, first["sections"]["grid"]["tiles"])
            self.assertEqual(first, second)

    def test_controls_are_structural_and_do_not_claim_enrollment(self):
        html = grid(tile(body='<button data-testid="commerce-tile-button">CANARY</button><svg data-testid="commerce-tile-icon"></svg>'))
        result = probe.inspect(html)
        self.assertEqual(1, result["sections"]["grid"]["buttons"])
        self.assertEqual(1, result["sections"]["grid"]["icons"])
        self.assertEqual("not_established", result["source_admission"])
        self.assertNotIn("enrolled", json.dumps(result))

    def test_text_links_fields_scripts_and_errors_do_not_leak(self):
        secret = "SENSITIVE_CANARY_BALANCE_CREDENTIAL_CODE_COOKIE"
        html = '<input value="' + secret + '"><script>' + secret + '</script>'
        html += grid(tile(secret, extra='href="javascript:' + secret + '" aria-label="' + secret + '"', body=secret))
        encoded = json.dumps(probe.inspect(html))
        self.assertNotIn(secret, encoded)
        self.assertEqual(1, json.loads(encoded)["links"]["javascript"])

    def test_inactive_templates_do_not_create_offer_rows(self):
        html = '<template>' + grid(tile()) + '</template>' + grid(tile())
        self.assertEqual(1, probe.inspect(html)["sections"]["grid"]["tiles"])

    def test_nested_tiles_and_duplicate_identity_attributes_fail_closed(self):
        for html in [grid(tile(body=tile())), grid('<a data-testid="commerce-tile" id="a" id="b"></a>')]:
            with self.assertRaises(probe.InvalidCapture):
                probe.inspect(html)

    def test_cli_reads_a_saved_file_and_emits_only_json(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "private-name.html"
            path.write_text(grid(tile("PRIVATE_CANARY")), encoding="utf-8")
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(0, probe.main([str(path)]))
            self.assertEqual(1, json.loads(out.getvalue())["sections"]["grid"]["tiles"])
            self.assertNotIn("PRIVATE_CANARY", out.getvalue())
            self.assertNotIn("private-name", out.getvalue())

    def test_size_and_depth_limits_return_fixed_errors(self):
        with self.assertRaises(probe.InvalidCapture):
            probe.inspect('<div>' * (probe.MAX_DEPTH + 1))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            self.assertEqual(2, probe.main(["a-file-that-does-not-exist.html"]))
        self.assertEqual({"error": "unreadable_capture"}, json.loads(out.getvalue()))

    def test_stdin_rejects_empty_invalid_and_oversized_bytes_without_echo(self):
        from types import SimpleNamespace
        from unittest.mock import patch
        for data in [b"", b"\xff", b"PRIVATE_CANARY" * 8]:
            out = io.StringIO()
            with patch.object(probe, "MAX_BYTES", 32), patch.object(probe.sys, "stdin", SimpleNamespace(buffer=io.BytesIO(data))), contextlib.redirect_stdout(out):
                self.assertEqual(2, probe.main(["--stdin"]))
            self.assertEqual({"error": "invalid_capture"}, json.loads(out.getvalue()))

    def test_stdin_valid_capture_and_malformed_capture_have_fixed_output(self):
        from types import SimpleNamespace
        from unittest.mock import patch
        for source, code in [(grid(tile()), 0), (grid(tile(body=tile())), 2)]:
            out = io.StringIO()
            with patch.object(probe.sys, "stdin", SimpleNamespace(buffer=io.BytesIO(source.encode()))), contextlib.redirect_stdout(out):
                self.assertEqual(code, probe.main(["--stdin"]))
            self.assertNotIn("offer-secret", out.getvalue())
            self.assertIsInstance(json.loads(out.getvalue()), dict)

    def test_source_carousel_prefix_resolves_only_to_the_same_unique_grid_identity(self):
        html = grid(tile("PRIVATE_OFFER"))
        html += '<section class="carouselOfferTileContainer">' + tile("carousel_3_PRIVATE_OFFER") + '</section>'
        result = probe.inspect(html)
        self.assertEqual(0, result["identity"]["cross_section_dom_id_matches"])
        self.assertEqual(2, result["identity"]["distinct_dom_id_groups"])
        source = result["source_identity"]
        self.assertEqual(1, source["resolved_prefixed_carousel_tiles"])
        self.assertEqual(1, source["carousel_grid_id_matches"])
        self.assertEqual(1, source["grid_carousel_offer_groups"])
        self.assertEqual("not_established", result["source_admission"])
        self.assertNotIn("PRIVATE", json.dumps(result))

    def test_unmatched_or_different_prefixes_never_remove_a_carousel_only_offer(self):
        for identity, unresolved in [("carousel_3_DIFFERENT", 1), ("carousel_bad_PRIVATE_OFFER", 0), ("other_3_PRIVATE_OFFER", 0)]:
            html = grid(tile("PRIVATE_OFFER")) + '<section class="carouselOfferTileContainer">' + tile(identity) + '</section>'
            source = probe.inspect(html)["source_identity"]
            self.assertEqual(0, source["resolved_prefixed_carousel_tiles"])
            self.assertEqual(unresolved, source["unresolved_prefixed_carousel_tiles"])
            self.assertEqual(2, source["grid_carousel_offer_groups"])

    def test_exact_grid_identity_takes_precedence_over_a_prefix_candidate(self):
        html = grid(tile("PRIVATE_OFFER") + tile("carousel_3_PRIVATE_OFFER"))
        html += '<section class="carouselOfferTileContainer">' + tile("carousel_3_PRIVATE_OFFER") + '</section>'
        source = probe.inspect(html)["source_identity"]
        self.assertEqual(0, source["resolved_prefixed_carousel_tiles"])
        self.assertEqual(1, source["carousel_grid_id_matches"])
        self.assertEqual(2, source["grid_carousel_offer_groups"])

    def test_duplicate_grid_identity_blocks_prefix_resolution(self):
        html = grid(tile("PRIVATE_OFFER") + tile("PRIVATE_OFFER"))
        html += '<section class="carouselOfferTileContainer">' + tile("carousel_3_PRIVATE_OFFER") + '</section>'
        source = probe.inspect(html)["source_identity"]
        self.assertEqual(1, source["grid_id_conflicts"])
        self.assertEqual(0, source["resolved_prefixed_carousel_tiles"])
        self.assertEqual(1, source["unresolved_prefixed_carousel_tiles"])
        self.assertEqual(2, source["grid_carousel_offer_groups"])

    def test_prefix_candidates_in_inactive_or_unrelated_sections_do_not_match(self):
        html = grid(tile("PRIVATE_OFFER")) + '<template><section class="carouselOfferTileContainer">' + tile("carousel_3_PRIVATE_OFFER") + '</section></template>'
        html += tile("carousel_4_PRIVATE_OFFER")
        source = probe.inspect(html)["source_identity"]
        self.assertEqual(0, source["resolved_prefixed_carousel_tiles"])
        self.assertEqual(1, source["grid_carousel_offer_groups"])

    def test_multiple_grids_cannot_resolve_a_prefixed_carousel_identity(self):
        html = grid(tile("PRIVATE_A")) + grid(tile("PRIVATE_B"))
        html += '<section class="carouselOfferTileContainer">' + tile("carousel_3_PRIVATE_A") + '</section>'
        source = probe.inspect(html)["source_identity"]
        self.assertEqual(0, source["resolved_prefixed_carousel_tiles"])
        self.assertEqual(1, source["unresolved_prefixed_carousel_tiles"])
        self.assertEqual(3, source["grid_carousel_offer_groups"])

    def test_source_grid_positions_cover_dynamic_reported_totals_without_text(self):
        for count in (1, 7, 13):
            body = "".join(tile(f"fixture-{i}", extra=f'aria-label="{i} of {count} PRIVATE_CANARY"') for i in range(1, count + 1))
            result = probe.inspect(grid('<div class="carouselExploreMoreGridContainer">' + body + '</div>'))
            evidence = result["grid_position_evidence"]
            self.assertTrue(evidence["positions_cover_reported_total"])
            self.assertEqual(count, evidence["reported_total"])
            self.assertEqual(count, evidence["distinct_positions"])
            self.assertNotIn("PRIVATE_CANARY", json.dumps(result))
            self.assertEqual("not_established", result["source_admission"])

    def test_missing_duplicate_inconsistent_and_invalid_grid_positions_remain_partial(self):
        for labels in (("1 of 3", "3 of 3"), ("1 of 2", "1 of 2"), ("1 of 1", "2 of 2"), ("0 of 2", "2 of 2"), ("1 of 2", "PRIVATE"), ("1 of 999999999",)):
            body = "".join(tile(f"fixture-{i}", extra=f'aria-label="{label}"') for i, label in enumerate(labels))
            result = probe.inspect(grid('<div class="carouselExploreMoreGridContainer">' + body + '</div>'))
            self.assertFalse(result["grid_position_evidence"]["positions_cover_reported_total"])

    def test_virtual_or_multiple_grids_never_report_full_position_coverage(self):
        row = tile("fixture", extra='aria-label="1 of 1"')
        virtual = grid('<div class="carouselExploreMoreVirtualGridContainer">' + row + '</div>')
        ordinary = grid('<div class="carouselExploreMoreGridContainer">' + row + '</div>')
        for html in (virtual, ordinary + ordinary):
            self.assertFalse(probe.inspect(html)["grid_position_evidence"]["positions_cover_reported_total"])

    def test_carousel_and_inactive_position_labels_do_not_change_the_grid_total(self):
        row = tile("fixture", extra='aria-label="1 of 1"')
        html = grid('<div class="carouselExploreMoreGridContainer">' + row + '</div>')
        html += '<section class="carouselOfferTileContainer">' + tile("other", extra='aria-label="99 of 99"') + '</section>'
        html += '<template>' + grid(row) + '</template>'
        result = probe.inspect(html)["grid_position_evidence"]
        self.assertTrue(result["positions_cover_reported_total"])
        self.assertEqual(1, result["reported_total"])

    def test_node_budget_is_enforced_for_markup_without_offers(self):
        from unittest.mock import patch
        with patch.object(probe, "MAX_NODES", 3):
            with self.assertRaises(probe.InvalidCapture):
                probe.inspect("<div>" * 4)


    def test_multiple_captures_compare_identity_without_exporting_it(self):
        values = [grid(tile("PRIVATE_CANARY_A") + tile("PRIVATE_CANARY_B")), grid(tile("PRIVATE_CANARY_B") + tile("PRIVATE_CANARY_C"))]
        result = probe.inspect_many(iter(values))
        self.assertEqual([{"left": 0, "right": 1, "dom_id_matches": 1}], result["comparisons"])
        self.assertNotIn("PRIVATE_CANARY", json.dumps(result))
        self.assertEqual("not_established", result["source_admission"])

    def test_redacted_ids_do_not_match_between_captures(self):
        result = probe.inspect_many([grid(tile("#")), grid(tile("#"))])
        self.assertEqual(0, result["comparisons"][0]["dom_id_matches"])

    def test_comparison_rejects_empty_and_excessive_capture_sets(self):
        from unittest.mock import patch
        with self.assertRaises(probe.InvalidCapture):
            probe.inspect_many([])
        with patch.object(probe, "MAX_CAPTURES", 1):
            with self.assertRaises(probe.InvalidCapture):
                probe.inspect_many([grid(tile()), grid(tile())])


    def test_added_offers_link_container_is_not_the_carousel(self):
        html = '<div class="addedOfferContainer">' + tile() + '</div>'
        result = probe.inspect(html)
        self.assertEqual(0, result["sections"]["carousel"]["tiles"])
        self.assertEqual(1, result["sections"]["other"]["tiles"])



if __name__ == "__main__":
    unittest.main()
