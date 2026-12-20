import { usePageMotion } from "@/hooks/usePageMotion";
import { Outlet } from "react-router";
import { Header } from "@/components/common/Header";
import { Footer } from "@/components/common/Footer";
import "./user-shell.css";

export function MainLayout() {
  const stage = usePageMotion();
  return (
    <div className="hf-page-shell">
      <Header />
      <div className="hf-main-stage" ref={stage}>
        <Outlet />
      </div>
      <Footer />
    </div>
  );
}
