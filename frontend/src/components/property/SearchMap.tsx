import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router";
import { getLeaflet, loadLeaflet } from "@/lib/leaflet";
import type { PropertyItem } from "./PropertyCard";

export function SearchMap({ items }: { items: PropertyItem[] }) {
  const container = useRef<HTMLDivElement>(null);
  const navigate = useNavigate();
  const [message, setMessage] = useState("");

  useEffect(() => {
    let cancelled = false;
    let dispose: (() => void) | undefined;
    const points = items.flatMap(({ lat, lng, ...item }) =>
      lat != null && lng != null && Math.abs(lat) <= 90 && Math.abs(lng) <= 180
        ? [{ item, coords: [lat, lng] as [number, number] }] : []
    );
    if (!points.length) {
      setMessage(items.length ? "Tin đăng chưa có tọa độ hợp lệ." : "Không có tin trong vùng lọc hiện tại.");
      return;
    }

    setMessage("Đang tải bản đồ…");
    loadLeaflet().then(() => {
      if (cancelled || !container.current) return;
      const L = getLeaflet();
      const map = L.map(container.current, { scrollWheelZoom: false });
      dispose = () => map.remove();
      L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
        maxZoom: 19,
        attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
      }).addTo(map);
      for (const { item, coords } of points) {
        const price = document.createElement("span");
        price.textContent = item.price;
        const icon = L.divIcon({ className: "sp-price-pin", html: price, iconSize: [0, 0] });
        L.marker(coords, { icon, title: item.title, riseOnHover: true })
          .addTo(map)
          .on("click", () => navigate(`/tin-dang/${item.id}`));
      }
      map.fitBounds(points.map(p => p.coords), { padding: [70, 48], maxZoom: 16 });
      setMessage("");
    }).catch(() => {
      if (!cancelled) setMessage("Không tải được bản đồ. Bạn có thể chuyển sang xem danh sách.");
    });

    return () => {
      cancelled = true;
      dispose?.();
    };
  }, [items, navigate]);

  return (
    <div className="sp-map-stage">
      <div ref={container} className="sp-real-map" />
      {message && <p role="status">{message}</p>}
    </div>
  );
}
