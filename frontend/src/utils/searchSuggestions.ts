import type { PropertyItem } from "../components/property/PropertyCard";

/** Giữ thứ tự xếp hạng của API trong mỗi nhóm, ưu tiên tin chưa xuất hiện ở trang hiện tại. */
export function selectSearchSuggestions(
  recommendations: PropertyItem[],
  results: PropertyItem[],
  sponsored: PropertyItem[],
) {
  const excluded = new Set(sponsored.map(item => item.id));
  const regular = results.filter(item => !excluded.has(item.id));
  const visible = new Set(regular.map(item => item.id));
  const unseen: PropertyItem[] = [];
  const repeated: PropertyItem[] = [];

  for (const item of recommendations) {
    if (!item.id || excluded.has(item.id)) continue;
    excluded.add(item.id);
    if (visible.has(item.id)) repeated.push(item);
    else unseen.push(item);
  }

  if (unseen.length || repeated.length) {
    return { items: [...unseen, ...repeated].slice(0, 3), fromResults: false };
  }
  // Giống main khi không có gợi ý tự nhiên. Không lấy tin tài trợ thay thế.
  return { items: regular.slice(0, 3), fromResults: true };
}
