// Dùng chung cho form đăng tin và bản đồ tìm kiếm. Chỉ tải khi mở bản đồ.
// eslint-disable-next-line @typescript-eslint/no-explicit-any
export const getLeaflet = () => (window as any).L;

let loading: Promise<void> | undefined;

export function loadLeaflet(): Promise<void> {
  if (getLeaflet()) return Promise.resolve();
  if (!loading) {
    loading = new Promise<void>((resolve, reject) => {
      const css = document.createElement("link");
      css.rel = "stylesheet";
      css.href = "https://unpkg.com/leaflet@1.9.4/dist/leaflet.css";
      css.crossOrigin = "";
      const js = document.createElement("script");
      js.id = "leaflet-js";
      js.src = "https://unpkg.com/leaflet@1.9.4/dist/leaflet.js";
      js.crossOrigin = "";
      js.onload = () => resolve();
      js.onerror = () => {
        js.remove();
        css.remove();
        loading = undefined;
        reject(new Error("Không tải được bản đồ."));
      };
      document.head.prepend(css);
      document.head.appendChild(js);
    });
  }
  return loading;
}
