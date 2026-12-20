import assert from "node:assert/strict";
import test from "node:test";
import { selectSearchSuggestions } from "../src/utils/searchSuggestions.ts";

const listings = (...ids) => ids.map(id => ({ id }));

test("Ưu tiên gợi ý chưa xuất hiện, loại bản trùng và tin tài trợ", () => {
  const selected = selectSearchSuggestions(
    listings("a", "b", "b", "c", "d", "e", "f"), listings("a"), listings("c")
  );
  assert.deepEqual(selected, { items: listings("b", "d", "e"), fromResults: false });
});

test("Khi gợi ý rỗng hoặc lỗi, hiển thị tối đa ba tin thường như main", () => {
  const selected = selectSearchSuggestions([], listings("a", "b", "c", "d"), []);
  assert.deepEqual(selected, { items: listings("a", "b", "c"), fromResults: true });
});

test("Không dùng tin tài trợ khi không có tin thường", () => {
  assert.deepEqual(selectSearchSuggestions(listings("a"), [], listings("a")).items, []);
});

test("Khi bộ lọc không có kết quả vẫn hiển thị gợi ý của API", () => {
  const selected = selectSearchSuggestions(listings("z", "a"), [], []);
  assert.deepEqual(selected, { items: listings("z", "a"), fromResults: false });
});
