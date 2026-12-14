import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate } from "react-router";
import { useAuth } from "@/hooks/useAuth";
import { searchService } from "@/services/searchService";
import { favoriteService } from "@/services/favoriteService";
import { formatGiaGocVaDonVi, type LoaiBds } from "@/utils/priceFormatter";
import locations from "@/data/locations.json";
import { recommendationService } from "@/services/recommendationService";
import type { GoiYResponse } from "@/types/recommendation";
import "./home-page.css";

type IconName =
  | "home"
  | "user"
  | "search"
  | "chevron"
  | "heart"
  | "pin"
  | "area"
  | "bed"
  | "arrow"
  | "plus";

function Icon({ name }: { name: IconName }) {
  const paths: Record<IconName, React.ReactNode> = {
    home: (
      <>
        <path d="m3 11 9-7 9 7" />
        <path d="M5 10v10h14V10M9 20v-6h6v6" />
      </>
    ),
    user: (
      <>
        <circle cx="12" cy="8" r="3.5" />
        <path d="M5.5 20a6.5 6.5 0 0 1 13 0" />
      </>
    ),
    search: (
      <>
        <circle cx="10.8" cy="10.8" r="5.7" />
        <path d="m15.2 15.2 4 4" />
      </>
    ),
    chevron: <path d="m7 10 5 5 5-5" />,
    heart: (
      <path d="M20.8 8.5c0 5.5-8.8 10.4-8.8 10.4S3.2 14 3.2 8.5A4.3 4.3 0 0 1 11 6l1 1.2L13 6a4.3 4.3 0 0 1 7.8 2.5Z" />
    ),
    pin: (
      <>
        <path d="M20 10c0 5-8 11-8 11S4 15 4 10a8 8 0 1 1 16 0Z" />
        <circle cx="12" cy="10" r="2.5" />
      </>
    ),
    area: <path d="M5 9V5h4M15 5h4v4M19 15v4h-4M9 19H5v-4" />,
    bed: (
      <>
        <path d="M3 17v-6h18v6M5 17v2M19 17v2M3 14h18" />
        <path d="M5 11V8h5a3 3 0 0 1 3 3" />
      </>
    ),
    arrow: <path d="M5 12h14m-5-5 5 5-5 5" />,
    plus: <path d="M12 5v14M5 12h14" />,
  };

  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      {paths[name]}
    </svg>
  );
}

const categories: { number: string; name: string; apiType: LoaiBds }[] = [
  { number: "01", name: "Căn hộ chung cư", apiType: "can_ho" },
  { number: "02", name: "Nhà riêng", apiType: "nha_rieng" },
  { number: "03", name: "Đất nền", apiType: "dat" },
  { number: "04", name: "Phòng trọ", apiType: "phong_tro" },
  { number: "05", name: "Khác", apiType: "khac" },
];

const cities = [
  {
    name: "TP. Hồ Chí Minh",
    apiKhuVuc: "Hồ Chí Minh",
    image:
      "https://images.unsplash.com/photo-1583417319070-4a69db38a482?auto=format&fit=crop&w=900&q=80",
  },
  {
    name: "Hà Nội",
    apiKhuVuc: "Hà Nội",
    image:
      "https://images.unsplash.com/photo-1689080541115-5acffbf0a083?q=80&w=686&auto=format&fit=crop",
  },
  {
    name: "Đà Nẵng",
    apiKhuVuc: "Đà Nẵng",
    image:
      "https://images.unsplash.com/photo-1559592413-7cec4d0cae2b?auto=format&fit=crop&w=900&q=80",
  },
];

const demandOptions = ["Tất cả", "Mua bán", "Cho thuê"];
const provinceOptions = ["Tất cả", ...locations.provinces.map(({ name }) => name)];
const propertyTypeOptions = [
  "Tất cả",
  "Căn hộ chung cư",
  "Nhà riêng",
  "Đất nền",
  "Phòng trọ",
  "Khác",
];

const formatProvinceLabel = (province: string) =>
  province.replace(/^Thành phố /, "TP. ").replace(/^Tỉnh /, "");

function normalizeVietnamese(text: string): string {
  return text
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/đ/g, "d")
    .replace(/Đ/g, "D")
    .toLowerCase()
    .trim();
}

const normalizeProvinceName = (province: string) =>
  province
    .replace(/^(Thành phố|Tỉnh|TP\.)\s*/, "")
    .trim()
    .toLocaleLowerCase("vi");

export function HomePage() {
  const navigate = useNavigate();
  const { isAuthenticated, isUser, user } = useAuth();
  const [liked, setLiked] = useState<string[]>([]);
  const [togglingFavoriteIds, setTogglingFavoriteIds] = useState<string[]>([]);
  const [activeFilter, setActiveFilter] = useState<
    "demand" | "province" | "propertyType" | null
  >(null);
  const [selectedDemand, setSelectedDemand] = useState("Tất cả");
  const [selectedProvince, setSelectedProvince] = useState("Tất cả");
  const [provinceSearchText, setProvinceSearchText] = useState("");
  const [selectedPropertyType, setSelectedPropertyType] = useState(propertyTypeOptions[0]);
  const [categoryCounts, setCategoryCounts] = useState<Partial<Record<LoaiBds, number>>>({});
  const [cityCounts, setCityCounts] = useState<Record<string, number>>({});

  // State kết nối API Gợi ý (FR-03 / UC-03)
  const [recommendations, setRecommendations] = useState<GoiYResponse | null>(null);
  const [loadingRecommendations, setLoadingRecommendations] = useState(true);
  const [loiGoiY, setLoiGoiY] = useState(false);
  const [luotTaiGoiY, setLuotTaiGoiY] = useState(0);
  const [dangTaiYeuThich, setDangTaiYeuThich] = useState(false);
  const [loiYeuThich, setLoiYeuThich] = useState(false);
  const [luotTaiYeuThich, setLuotTaiYeuThich] = useState(0);
  const [userCoords, setUserCoords] = useState<{ viDo: number; kinhDo: number } | null>(null);

  const filterCardRef = useRef<HTMLElement>(null);

  const filteredProvinceOptions = useMemo(() => {
    if (!provinceSearchText.trim()) return provinceOptions;
    const norm = normalizeVietnamese(provinceSearchText);
    return provinceOptions.filter((option) =>
      normalizeVietnamese(option).includes(norm)
    );
  }, [provinceSearchText]);

  const toggleLiked = async (listingId?: string) => {
    if (!listingId) return;
    if (!isAuthenticated || !isUser || !user?.emailDaXacMinh) {
      navigate("/dang-nhap", {
        state: { from: { pathname: `/tin-dang/${listingId}` } },
      });
      return;
    }
    if (togglingFavoriteIds.includes(listingId)) return;

    const shouldAdd = !liked.includes(listingId);
    setTogglingFavoriteIds((current) => [...current, listingId]);
    try {
      if (shouldAdd) {
        await favoriteService.addFavorite(listingId);
        setLiked((current) => [...new Set([...current, listingId])]);
      } else {
        await favoriteService.removeFavorite(listingId);
        setLiked((current) => current.filter((id) => id !== listingId));
      }
    } catch (error) {
      console.warn("Không thể cập nhật danh sách yêu thích:", error);
    } finally {
      setTogglingFavoriteIds((current) => current.filter((id) => id !== listingId));
    }
  };

  const handleSearch = () => {
    const params = new URLSearchParams({
      transaction: selectedDemand,
      city: selectedProvince,
      propertyType:
        selectedPropertyType === "Tất cả" ? "Tất cả" : selectedPropertyType,
    });

    navigate(`/tim-kiem?${params.toString()}`);
  };

  // Tải danh sách gợi ý từ API GET /api/recommendations (FR-03 / UC-03, AC-03.1, AC-03.2, AC-03.3)
  useEffect(() => {
    let isMounted = true;
    setRecommendations(null);
    setLoadingRecommendations(true);
    setUserCoords(null);

    const fetchGoiY = async (coords?: { viDo: number; kinhDo: number }) => {
      setLoadingRecommendations(true);
      setLoiGoiY(false);
      try {
        const queryParams = {
          viDo: coords?.viDo,
          kinhDo: coords?.kinhDo,
          limit: 12,
        };
        const res = await recommendationService.layDanhSachGoiY(queryParams);
        if (isMounted) {
          setRecommendations(res);
        }
      } catch (err) {
        console.warn("Không thể tải danh sách gợi ý từ API:", err);
        if (isMounted) setLoiGoiY(true);
      } finally {
        if (isMounted) {
          setLoadingRecommendations(false);
        }
      }
    };

    // Kiểm tra và xin quyền GPS (AC-03.1, Q14)
    if (typeof navigator !== "undefined" && "geolocation" in navigator) {
      navigator.geolocation.getCurrentPosition(
        (pos) => {
          if (!isMounted) return;
          const coords = {
            viDo: pos.coords.latitude,
            kinhDo: pos.coords.longitude,
          };
          setUserCoords(coords);
          fetchGoiY(coords);
        },
        () => {
          // Người dùng từ chối cấp quyền GPS -> Backend tự động fallback về TP.HCM (AC-03.1, Q14)
          if (!isMounted) return;
          fetchGoiY();
        },
        { timeout: 5000 }
      );
    } else {
      fetchGoiY();
    }

    return () => {
      isMounted = false;
    };
  }, [isAuthenticated, user?.id, luotTaiGoiY]);

  useEffect(() => {
    let isMounted = true;
    setLiked([]);
    setDangTaiYeuThich(false);
    setLoiYeuThich(false);
    if (!isAuthenticated || !isUser || !user?.emailDaXacMinh) return;

    setDangTaiYeuThich(true);
    favoriteService
      .getAllFavoriteIds()
      .then((favoriteIds) => {
        if (isMounted) setLiked(favoriteIds);
      })
      .catch((error) => {
        console.warn("Không thể tải danh sách tin yêu thích:", error);
        if (isMounted) setLoiYeuThich(true);
      })
      .finally(() => {
        if (isMounted) setDangTaiYeuThich(false);
      });

    return () => {
      isMounted = false;
    };
  }, [isAuthenticated, isUser, user?.emailDaXacMinh, user?.id, luotTaiYeuThich]);

  useEffect(() => {
    const controller = new AbortController();

    Promise.all(
      categories.map(async (cat) => {
        const res = await searchService.searchListings(
          { loaiBds: cat.apiType, trang: 0, kichThuoc: 1 },
          controller.signal
        );
        return [cat.apiType, res.tuNhien.tongSo] as const;
      })
    )
      .then((entries) => {
        if (controller.signal.aborted) return;
        const nextCounts: Partial<Record<LoaiBds, number>> = {};
        for (const [apiType, total] of entries) {
          nextCounts[apiType] = total;
        }
        setCategoryCounts(nextCounts);
      })
      .catch(() => {
        // Giữ nguyên khi hủy request hoặc lỗi mạng
      });

    Promise.all(
      cities.map(async (city) => {
        const res = await searchService.searchListings(
          { khuVuc: city.apiKhuVuc, trang: 0, kichThuoc: 1 },
          controller.signal
        );
        return [city.name, res.tuNhien.tongSo] as const;
      })
    )
      .then((entries) => {
        if (controller.signal.aborted) return;
        const nextCityCounts: Record<string, number> = {};
        for (const [cityName, total] of entries) {
          nextCityCounts[cityName] = total;
        }
        setCityCounts(nextCityCounts);
      })
      .catch(() => {
        // Giữ nguyên khi hủy request hoặc lỗi mạng
      });

    return () => controller.abort();
  }, []);

  useEffect(() => {
    if (!activeFilter) return;

    const closeOnOutsideClick = (event: PointerEvent) => {
      if (!filterCardRef.current?.contains(event.target as Node)) setActiveFilter(null);
    };

    document.addEventListener("pointerdown", closeOnOutsideClick);
    return () => document.removeEventListener("pointerdown", closeOnOutsideClick);
  }, [activeFilter]);

  const filterDefinitions = [
    { key: "demand", label: "Nhu cầu", value: selectedDemand, options: demandOptions },
    {
      key: "province",
      label: "Khu vực",
      value: formatProvinceLabel(selectedProvince),
      options: provinceOptions,
    },
    {
      key: "propertyType",
      label: "Loại bất động sản",
      value: selectedPropertyType,
      options: propertyTypeOptions,
    },
  ] as const;

  return (
    <div>
      {/* 1. Hero & Thanh tìm kiếm nhanh */}
      <section className="home-hero" id="top">
        <div className="home-hero-copy">
          <p className="home-eyebrow">Tìm đúng nơi, chọn đúng nhà</p>
          <h1>
            Không gian sống <em>phù hợp với bạn.</em>
          </h1>
          <p className="home-description">
            Khám phá hàng nghìn bất động sản đã được kiểm duyệt và nhận gợi ý dựa trên nhu cầu thực tế của bạn.
          </p>
        </div>

        <div
          className="home-hero-image"
          role="img"
          aria-label="Không gian phòng khách hiện đại"
        />

        <section
          ref={filterCardRef}
          className="home-filter-card"
          aria-label="Tìm kiếm bất động sản"
        >
          {filterDefinitions.map((filter) => (
            <div className="home-filter-field" key={filter.key}>
              <button
                type="button"
                className={`home-filter-btn ${activeFilter === filter.key ? "active" : ""}`}
                onClick={() =>
                  setActiveFilter(activeFilter === filter.key ? null : filter.key)
                }
                aria-expanded={activeFilter === filter.key}
              >
                <small>{filter.label}</small>
                <strong>{filter.value}</strong>
                <Icon name="chevron" />
              </button>

              {activeFilter === filter.key && (
                <div className="home-filter-menu" role="group" aria-label={filter.label}>
                  {filter.key === "province" && (
                    <div
                      className="home-filter-search-box"
                      onClick={(event) => event.stopPropagation()}
                    >
                      <input
                        type="text"
                        placeholder="Tìm tỉnh, thành phố..."
                        value={provinceSearchText}
                        onChange={(event) => setProvinceSearchText(event.target.value)}
                        className="home-filter-search-input"
                        aria-label="Tìm kiếm tỉnh, thành phố"
                        autoFocus
                        onKeyDown={(event) => {
                          if (event.key === "Enter") {
                            event.preventDefault();
                            if (filteredProvinceOptions.length > 0) {
                              const match =
                                filteredProvinceOptions.find((o) => o !== "Tất cả") ||
                                filteredProvinceOptions[0];
                              setSelectedProvince(match);
                              setProvinceSearchText("");
                              setActiveFilter(null);
                            }
                          }
                        }}
                      />
                      <button
                        type="button"
                        className="home-filter-search-btn"
                        aria-label="Tìm kiếm"
                        tabIndex={-1}
                      >
                        <Icon name="search" />
                      </button>
                    </div>
                  )}
                  <div className="home-filter-options">
                    {(filter.key === "province" ? filteredProvinceOptions : filter.options).map(
                      (option) => (
                        <button
                          key={option}
                          type="button"
                          className={`home-filter-option ${
                            (filter.key === "demand" && option === selectedDemand) ||
                            (filter.key === "province" && option === selectedProvince) ||
                            (filter.key === "propertyType" &&
                              option === selectedPropertyType)
                              ? "active"
                              : ""
                          }`}
                          onClick={() => {
                            if (filter.key === "demand") setSelectedDemand(option);
                            if (filter.key === "province") {
                              setSelectedProvince(option);
                              setProvinceSearchText("");
                            }
                            if (filter.key === "propertyType")
                              setSelectedPropertyType(option);
                            setActiveFilter(null);
                          }}
                        >
                          {option}
                        </button>
                      )
                    )}
                    {filter.key === "province" && filteredProvinceOptions.length === 0 && (
                      <div className="home-filter-empty">
                        Không tìm thấy tỉnh / thành phố phù hợp
                      </div>
                    )}
                  </div>
                </div>
              )}
            </div>
          ))}

          <button
            className="home-search-button"
            type="button"
            onClick={handleSearch}
          >
            <Icon name="search" />
            Tìm kiếm
          </button>
        </section>
      </section>

      {loiYeuThich && (
        <div className="home-empty-notice" role="alert">
          <p>Chưa đọc được danh sách tin đã lưu.</p>
          <button type="button" onClick={() => setLuotTaiYeuThich((luot) => luot + 1)}>Thử lại</button>
        </div>
      )}

      {/* 2. Danh mục loại bất động sản */}
      <section className="home-section">
        <p className="home-eyebrow">Khám phá</p>
        <h2>Bạn đang tìm kiếm điều gì?</h2>
        <div className="home-category-grid">
          {categories.map(({ number, name, apiType }) => {
            const countValue = categoryCounts[apiType];
            const countLabel =
              countValue !== undefined
                ? `${countValue.toLocaleString("vi-VN")} tin`
                : "Đang cập nhật";
            return (
              <Link
                to={`/tim-kiem?propertyType=${encodeURIComponent(name)}`}
                className="home-category"
                key={name}
              >
                <small>{number}</small>
                <div>
                  <strong>{name}</strong>
                  <span>{countLabel}</span>
                </div>
                <Icon name="arrow" />
              </Link>
            );
          })}
        </div>
      </section>

      {/* 3a. Bất động sản được tài trợ (FR-03 / UC-03, BR-06, Q16, AC-02.4) */}
      {recommendations?.duocTaiTro && recommendations.duocTaiTro.length > 0 && (
        <section className="home-section home-sponsored-section">
          <div className="home-section-heading">
            <div>
              <p className="home-eyebrow">Đối tác & Gói nổi bật</p>
              <h2>Bất động sản được tài trợ</h2>
            </div>
            <Link to="/tim-kiem">
              Xem tất cả <Icon name="arrow" />
            </Link>
          </div>

          <div className="home-property-grid">
            {recommendations.duocTaiTro.map((item, index) => {
              const imageUrl = recommendationService.resolveImageUrl(item.anhDaiDienId, index);
              const priceFormatted = formatGiaGocVaDonVi(
                String(item.giaGoc ?? ""),
                item.donViGia
              );
              const key = item.tinId || `sponsored-${index}`;

              return (
                <article className="home-property" key={key}>
                  <div
                    className="home-property-image"
                    style={{ backgroundImage: `url("${imageUrl}")` }}
                  >
                    <span className="home-sponsored-tag">Được tài trợ</span>
                    {(!isAuthenticated || isUser) && (
                      <button
                        type="button"
                        className={liked.includes(item.tinId) ? "liked" : ""}
                        onClick={() => toggleLiked(item.tinId)}
                        disabled={dangTaiYeuThich || loiYeuThich || togglingFavoriteIds.includes(item.tinId)}
                        aria-pressed={liked.includes(item.tinId)}
                        aria-label="Yêu thích"
                      >
                        <Icon name="heart" />
                      </button>
                    )}
                  </div>
                  <div className="home-property-body">
                    <strong className="home-price">{priceFormatted}</strong>
                    <h3>
                      <Link
                        to={`/tin-dang/${item.tinId}`}
                        style={{ color: "inherit", textDecoration: "none" }}
                      >
                        {item.tieuDe}
                      </Link>
                    </h3>
                    <p>
                      <Icon name="pin" />
                      {item.diaChi || item.khuVuc}
                    </p>
                    <div className="home-meta">
                      <span>
                        <Icon name="area" />
                        {item.dienTichM2} m²
                      </span>
                      {item.khoangCachKm !== null && item.khoangCachKm !== undefined && (
                        <span className="home-distance-chip">
                          Cách {typeof item.khoangCachKm === "number" ? item.khoangCachKm.toFixed(1) : item.khoangCachKm} km
                        </span>
                      )}
                    </div>
                  </div>
                </article>
              );
            })}
          </div>
        </section>
      )}

      {/* 3b. Bất động sản gợi ý cho bạn (FR-03 / UC-03, AC-03.1, AC-03.2, AC-03.3) */}
      <section className="home-section home-featured">
        <div className="home-section-heading">
          <div>
            <p className="home-eyebrow">Dành riêng cho bạn</p>
            <h2>Bất động sản gợi ý cho bạn</h2>
            <div className="home-context-badge">
              <Icon name="pin" />
              <span>
                {userCoords
                  ? "Gợi ý gần vị trí hiện tại của bạn"
                  : recommendations?.dungViTriMacDinh || recommendations?.nguCanh?.includes("MAC_DINH")
                  ? "Gợi ý theo vị trí mặc định TP. Hồ Chí Minh"
                  : isAuthenticated
                  ? "Dựa trên sở thích & lịch sử tương tác"
                  : "Ưu tiên gần vị trí và tin mới nhất"}
              </span>
            </div>
          </div>
          <Link to="/tim-kiem">
            Xem tất cả <Icon name="arrow" />
          </Link>
        </div>

        {/* Loading skeleton */}
        {loadingRecommendations && !recommendations && (
          <div className="home-property-grid">
            {[1, 2, 3].map((n) => (
              <div className="home-skeleton-card" key={n}>
                <div className="home-skeleton-img" />
                <div className="home-skeleton-body">
                  <div className="home-skeleton-line" style={{ width: "40%" }} />
                  <div className="home-skeleton-line" style={{ width: "80%" }} />
                  <div className="home-skeleton-line" style={{ width: "60%" }} />
                </div>
              </div>
            ))}
          </div>
        )}

        {/* Danh sách gợi ý tự nhiên */}
        {(!loadingRecommendations || recommendations) && (
          <div className="home-property-grid">
            {recommendations && recommendations.goiYTuNhien.length > 0 ? (
              recommendations.goiYTuNhien.map((item, index) => {
                const imageUrl = recommendationService.resolveImageUrl(item.anhDaiDienId, index);
                const priceFormatted = formatGiaGocVaDonVi(
                  String(item.giaGoc ?? ""),
                  item.donViGia
                );
                const typeLabel = recommendationService.mapLoaiBdsLabel(item.loaiBds);
                const key = item.tinId || `rec-${index}`;

                return (
                  <article className="home-property" key={key}>
                    <div
                      className="home-property-image"
                      style={{ backgroundImage: `url("${imageUrl}")` }}
                    >
                      <span>{typeLabel}</span>
                      {(!isAuthenticated || isUser) && (
                        <button
                          type="button"
                          className={liked.includes(item.tinId) ? "liked" : ""}
                          onClick={() => toggleLiked(item.tinId)}
                          disabled={dangTaiYeuThich || loiYeuThich || togglingFavoriteIds.includes(item.tinId)}
                          aria-pressed={liked.includes(item.tinId)}
                          aria-label="Yêu thích"
                        >
                          <Icon name="heart" />
                        </button>
                      )}
                    </div>
                    <div className="home-property-body">
                      <strong className="home-price">{priceFormatted}</strong>
                      <h3>
                        <Link
                          to={`/tin-dang/${item.tinId}`}
                          style={{ color: "inherit", textDecoration: "none" }}
                        >
                          {item.tieuDe}
                        </Link>
                      </h3>
                      <p>
                        <Icon name="pin" />
                        {item.diaChi || item.khuVuc}
                      </p>
                      <div className="home-meta">
                        <span>
                          <Icon name="area" />
                          {item.dienTichM2} m²
                        </span>
                        {item.khoangCachKm !== null && item.khoangCachKm !== undefined && (
                          <span className="home-distance-chip">
                            Cách {typeof item.khoangCachKm === "number" ? item.khoangCachKm.toFixed(1) : item.khoangCachKm} km
                          </span>
                        )}
                      </div>
                    </div>
                  </article>
                );
              })
            ) : loiGoiY ? (
              <div className="home-empty-notice" role="alert">
                <p>Không tải được danh sách gợi ý.</p>
                <button type="button" onClick={() => setLuotTaiGoiY((luot) => luot + 1)}>
                  Thử lại
                </button>
              </div>
            ) : (
              /* Fallback hoặc Empty State */
              <div className="home-empty-notice">
                <p>Hiện chưa có bất động sản gợi ý nào phù hợp trong khu vực này.</p>
                <Link to="/tim-kiem" style={{ color: "#04715c", fontWeight: 700 }}>
                  Khám phá toàn bộ tin đăng
                </Link>
              </div>
            )}
          </div>
        )}
      </section>

      {/* 4. Các thành phố lớn */}
      <section className="home-section">
        <div className="home-section-heading">
          <div>
            <p className="home-eyebrow">Khám phá theo khu vực</p>
            <h2>Bất động sản tại các thành phố lớn</h2>
          </div>
        </div>
        <div className="home-city-grid">
          {cities.map(({ name: city, image }) => {
            const province = locations.provinces.find(
              ({ name }) => normalizeProvinceName(name) === normalizeProvinceName(city)
            );
            const searchHref = province
              ? `/tim-kiem?city=${encodeURIComponent(province.name)}`
              : "/tim-kiem";
            const countVal = cityCounts[city];
            const countLabel =
              countVal !== undefined
                ? `${countVal.toLocaleString("vi-VN")} bất động sản`
                : "Đang cập nhật";
            return (
              <Link to={searchHref} className="home-city" key={city}>
                <div style={{ backgroundImage: `url("${image}")` }} />
                <strong>{city}</strong>
                <span>{countLabel}</span>
                <Icon name="arrow" />
              </Link>
            );
          })}
        </div>
      </section>

      {/* 5. Callout Đăng tin ngay */}
      <section
        className="home-callout"
        aria-label="Thông tin dành cho chủ bất động sản"
      >
        <span>
          <Icon name="home" />
        </span>
        <div>
          <h2>Bạn có bất động sản cần bán hoặc cho thuê?</h2>
          <p>
            Đăng tin dễ dàng, tiếp cận người tìm kiếm phù hợp và quản lý tin ngay trên HomeFinder.
          </p>
        </div>
        <button
          type="button"
          className="home-post-button"
          onClick={() => {
            if (isAuthenticated) {
              navigate("/dang-tin");
            } else {
              navigate("/dang-nhap", { state: { from: { pathname: "/dang-tin" } } });
            }
          }}
        >
          <Icon name="plus" /> Đăng tin ngay
        </button>
      </section>
    </div>
  );
}
