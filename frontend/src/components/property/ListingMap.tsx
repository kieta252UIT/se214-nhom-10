import { useEffect, useRef, useState } from "react";
import { loadLeaflet, streetTiles } from "@/lib/leaflet";

export function ListingMap({ lat, lng }: { lat: number; lng: number }) {
  const container = useRef<HTMLDivElement>(null);
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<"loading" | "ready" | "error">("loading");

  useEffect(() => {
    let active = true;
    let map: import("leaflet").Map | undefined;
    const timeout = window.setTimeout(() => setState("error"), 12000);
    loadLeaflet().then(L => {
      if (!active || !container.current) return;
      map = L.map(container.current, { scrollWheelZoom: false }).setView([lat, lng], 16);
      const tiles = streetTiles(L);
      let hasTiles = false;
      tiles.on("tileload", () => {
        if (!active || hasTiles) return;
        hasTiles = true;
        window.clearTimeout(timeout);
        setState("ready");
      });
      tiles.on("load", () => {
        if (active && !hasTiles) setState("error");
      });
      tiles.addTo(map);
      const icon = L.divIcon({ className: "pdp-map-pin", iconSize: [32, 32], iconAnchor: [16, 38] });
      L.marker([lat, lng], { icon, title: "Vị trí bất động sản" }).addTo(map);
    }).catch(() => {
      if (active) setState("error");
    });

    return () => {
      active = false;
      window.clearTimeout(timeout);
      map?.remove();
    };
  }, [lat, lng, attempt]);

  return (
    <div className="pdp-map-frame">
      <div ref={container} role="region" aria-label="Bản đồ vị trí bất động sản" className="pdp-map-canvas" />
      {state !== "ready" && (
        <div className="pdp-map-notice" role="status">
          {state === "loading" ? "Đang tải bản đồ…" : <>
            Không tải được nền bản đồ. Bạn có thể mở Google Maps ở trên.
            <button type="button" className="pdp-ext-map-link" onClick={() => {
              setState("loading");
              setAttempt(n => n + 1);
            }}>Thử lại</button>
          </>}
        </div>
      )}
    </div>
  );
}
