import { useEffect, useRef, useState } from "react";
import { AccountMenu } from "./AccountMenu";
import { Link, useLocation } from "react-router";
import { useAuth } from "@/hooks/useAuth";
import { NotificationPopover } from "@/components/common/NotificationPopover";

function HomeIcon() {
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
      <path d="m3 11 9-7 9 7" />
      <path d="M5 10v10h14V10M9 20v-6h6v6" />
    </svg>
  );
}

function BellIcon() {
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
      <path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9" />
      <path d="M13.73 21a2 2 0 0 1-3.46 0" />
    </svg>
  );
}

function getAvatarInitial(nameOrEmail?: string): string {
  if (!nameOrEmail) return "U";
  const trimmed = nameOrEmail.trim();
  if (!trimmed) return "U";
  const words = trimmed.split(/\s+/);
  const target = words[words.length - 1] || trimmed;
  return target.charAt(0).toUpperCase();
}

export function Header() {
  const { user, isAuthenticated, isUser, isKdv, isAdmin } = useAuth();
  const location = useLocation();

  const [openDropdown, setOpenDropdown] = useState<"notif" | "user" | null>(null);
  const actionsRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    setOpenDropdown(null);
  }, [location.pathname]);

  useEffect(() => {
    if (!openDropdown) return;

    const handleOutsideClick = (e: PointerEvent) => {
      if (!actionsRef.current?.contains(e.target as Node)) {
        setOpenDropdown(null);
      }
    };
    const handleEsc = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !actionsRef.current?.querySelector("dialog[open]")) {
        setOpenDropdown(null);
      }
    };

    document.addEventListener("pointerdown", handleOutsideClick);
    document.addEventListener("keydown", handleEsc);
    return () => {
      document.removeEventListener("pointerdown", handleOutsideClick);
      document.removeEventListener("keydown", handleEsc);
    };
  }, [openDropdown]);

  const isActive = (path: string) => {
    if (path === "/") return location.pathname === "/";
    return location.pathname.startsWith(path);
  };

  const displayName = user?.hoTen?.trim() || user?.email || "Tài khoản của bạn";
  const avatarInitial = getAvatarInitial(user?.hoTen || user?.email);

  return (
    <header className="hf-header">
      <Link className="hf-brand" to="/" aria-label="HomeFinder - Trang chủ">
        <span>
          <HomeIcon />
        </span>
        HomeFinder
      </Link>

      <nav className="hf-nav" aria-label="Điều hướng chính">
        <Link to="/" className={isActive("/") ? "active" : ""}>
          Trang chủ
        </Link>
        <Link to="/tim-kiem" className={isActive("/tim-kiem") ? "active" : ""}>
          Tìm kiếm
        </Link>
        <Link to="/quan-ly-tin" className={isActive("/quan-ly-tin") ? "active" : ""}>
          Quản lý tin đăng
        </Link>

        {isKdv && (
          <Link to="/kdv/dashboard" className={isActive("/kdv") ? "active" : ""}>
            Cổng Kiểm duyệt viên
          </Link>
        )}
        {isAdmin && (
          <Link to="/admin/dashboard" className={isActive("/admin") ? "active" : ""}>
            Cổng Quản trị viên
          </Link>
        )}
      </nav>

      <div className="hf-header-right" ref={actionsRef}>
        {isAuthenticated ? (
          <div className="hf-user-controls">
            {isUser && user && (
              <div className="hf-dropdown-anchor">
                <button
                  type="button"
                  className={`hf-notif-btn ${openDropdown === "notif" ? "active" : ""}`}
                  onClick={() =>
                    setOpenDropdown((curr) => (curr === "notif" ? null : "notif"))
                  }
                  aria-label="Thông báo"
                  aria-expanded={openDropdown === "notif"}
                  title="Thông báo"
                >
                  <BellIcon />
                </button>

                {openDropdown === "notif" && <NotificationPopover key={user.id} />}
              </div>
            )}

            {/* Nút hình tròn chứa Avatar + Menu tài khoản */}
            <div className="hf-dropdown-anchor">
              <button
                type="button"
                className={`hf-avatar-btn ${openDropdown === "user" ? "active" : ""}`}
                onClick={() =>
                  setOpenDropdown((curr) => (curr === "user" ? null : "user"))
                }
                aria-label={`Menu tài khoản ${displayName}`}
                aria-expanded={openDropdown === "user"}
                title={displayName}
              >
                <span>{avatarInitial}</span>
              </button>

              {openDropdown === "user" && <AccountMenu close={() => setOpenDropdown(null)} />}
            </div>
          </div>
        ) : (
          <Link className="hf-login-btn" to="/dang-nhap">
            Đăng nhập
          </Link>
        )}
      </div>
    </header>
  );
}
