// Vite tách Leaflet và CSS thành gói riêng, chỉ tải khi cần hiển thị bản đồ.
type Leaflet = typeof import("leaflet");
let leaflet: Leaflet | undefined;

export const getLeaflet = () => leaflet;

export async function loadLeaflet(): Promise<Leaflet> {
  const [module] = await Promise.all([import("leaflet"), import("leaflet/dist/leaflet.css")]);
  leaflet = module.default;
  return leaflet;
}

export function streetTiles(L: Leaflet) {
  return L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
    maxZoom: 19,
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
  });
}
