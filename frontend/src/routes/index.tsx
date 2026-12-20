import type { ComponentType } from "react";
import { createBrowserRouter, Navigate } from "react-router";
import { MainLayout } from "@/layouts/MainLayout";
import { AuthLayout } from "@/layouts/AuthLayout";
import { AdminLayout } from "@/layouts/AdminLayout";

import { ProtectedRoute } from "@/components/guards/ProtectedRoute";
import { RoleGuard } from "@/components/guards/RoleGuard";
import { GuestOnlyRoute } from "@/components/guards/GuestOnlyRoute";

import { HomePage } from "@/pages/public/HomePage";
import { SearchPage } from "@/pages/public/SearchPage";
import { PropertyDetailPage } from "@/pages/public/PropertyDetailPage";

// Kiểu của các trang tải sau được nạp ngay ở đây, đúng thứ tự cũ, để giao diện không đổi.
import "@/pages/auth/auth.css";
import "@/pages/user/upload-property.css";
import "@/pages/user/manage-property.css";

import { NotFoundPage } from "@/pages/error/NotFoundPage";
import { ForbiddenPage } from "@/pages/error/ForbiddenPage";

// Trang cần đăng nhập và trang xác thực được tách gói để trang công khai tải nhanh hơn (NFR-02).
function taiKhiMo<T extends string>(nap: () => Promise<Record<T, ComponentType>>, ten: T) {
  return async () => ({ Component: (await nap())[ten] });
}

export const router = createBrowserRouter([
  // 1. Nhóm Route công khai & giao dịch BĐS (MainLayout)
  {
    path: "/",
    element: <MainLayout />,
    children: [
      { index: true, element: <HomePage /> },
      { path: "tim-kiem", element: <SearchPage /> },
      { path: "tin-dang/:id", element: <PropertyDetailPage /> },
      { path: "quan-ly-tin", lazy: taiKhiMo(() => import("@/pages/user/MyPropertiesPage"), "MyPropertiesPage") },

      // Route yêu cầu đăng nhập (Người dùng)
      {
        element: <ProtectedRoute />,
        children: [
          { path: "dang-tin", lazy: taiKhiMo(() => import("@/pages/user/CreatePropertyPage"), "CreatePropertyPage") },
          { path: "tin-da-luu", lazy: taiKhiMo(() => import("@/pages/user/SavedPropertiesPage"), "SavedPropertiesPage") },
          { path: "vi-tien", lazy: taiKhiMo(() => import("@/pages/user/WalletPage"), "WalletPage") },
          { path: "thong-tin-ca-nhan", lazy: taiKhiMo(() => import("@/pages/user/ProfilePage"), "ProfilePage") },
          { path: "doi-mat-khau", lazy: taiKhiMo(() => import("@/pages/user/ChangePasswordPage"), "ChangePasswordPage") },
        ],
      },
    ],
  },

  // 2. Nhóm Route xác thực (AuthLayout)
  {
    element: (
      <GuestOnlyRoute>
        <AuthLayout />
      </GuestOnlyRoute>
    ),
    children: [
      { path: "dang-nhap", lazy: taiKhiMo(() => import("@/pages/auth/LoginPage"), "LoginPage") },
      { path: "dang-ky", lazy: taiKhiMo(() => import("@/pages/auth/RegisterPage"), "RegisterPage") },
      { path: "staff/login", lazy: taiKhiMo(() => import("@/pages/auth/StaffLoginPage"), "StaffLoginPage") },
    ],
  },
  {
    element: <AuthLayout />,
    children: [
      { path: "xac-minh-email", lazy: taiKhiMo(() => import("@/pages/auth/VerifyEmailPage"), "VerifyEmailPage") },
      { path: "auth/verify-email", lazy: taiKhiMo(() => import("@/pages/auth/VerifyEmailPage"), "VerifyEmailPage") },
      { path: "quen-mat-khau", lazy: taiKhiMo(() => import("@/pages/auth/ForgotPasswordPage"), "ForgotPasswordPage") },
      { path: "dat-lai-mat-khau", lazy: taiKhiMo(() => import("@/pages/auth/ForgotPasswordPage"), "ForgotPasswordPage") },
      { path: "auth/reset-password", lazy: taiKhiMo(() => import("@/pages/auth/ForgotPasswordPage"), "ForgotPasswordPage") },
    ],
  },

  // 3. Nhóm Route Kiểm duyệt viên & Quản trị viên (AdminLayout - Tách biệt quyền theo MaTranQuyenSprint1)
  {
    element: <ProtectedRoute />,
    children: [
      {
        element: <AdminLayout />,
        children: [
          // Chỉ dành riêng cho Kiểm duyệt viên (UC-13, UC-14)
          {
            element: <RoleGuard allowedRoles={["KDV"]} />,
            children: [
              { path: "kdv", element: <Navigate to="/kdv/dashboard" replace /> },
              { path: "kdv/dashboard", lazy: taiKhiMo(() => import("@/pages/kdv/KdvDashboardPage"), "KdvDashboardPage") },
              { path: "kdv/thong-tin-ca-nhan", lazy: taiKhiMo(() => import("@/pages/user/ProfilePage"), "ProfilePage") },
              { path: "kdv/doi-mat-khau", lazy: taiKhiMo(() => import("@/pages/user/ChangePasswordPage"), "ChangePasswordPage") },
              { path: "kdv/tham-dinh", lazy: taiKhiMo(() => import("@/pages/kdv/ModerationQueuePage"), "ModerationQueuePage") },
              { path: "kdv/bao-cao", lazy: taiKhiMo(() => import("@/pages/kdv/ReportHandlingPage"), "ReportHandlingPage") },
            ],
          },
          // Chỉ dành riêng cho Quản trị viên (UC-15 -> UC-24)
          {
            element: <RoleGuard allowedRoles={["ADMIN"]} />,
            children: [
              { path: "admin", element: <Navigate to="/admin/dashboard" replace /> },
              { path: "admin/dashboard", lazy: taiKhiMo(() => import("@/pages/admin/AdminOverviewPage"), "AdminOverviewPage") },
              { path: "admin/thong-tin-ca-nhan", lazy: taiKhiMo(() => import("@/pages/user/ProfilePage"), "ProfilePage") },
              { path: "admin/doi-mat-khau", lazy: taiKhiMo(() => import("@/pages/user/ChangePasswordPage"), "ChangePasswordPage") },
              { path: "admin/thong-ke", lazy: taiKhiMo(() => import("@/pages/admin/AdminDashboardPage"), "AdminDashboardPage") },
              { path: "admin/tai-khoan", lazy: taiKhiMo(() => import("@/pages/admin/UserManagementPage"), "UserManagementPage") },
              { path: "admin/doi-soat", lazy: taiKhiMo(() => import("@/pages/admin/ReconciliationPage"), "ReconciliationPage") },
              { path: "admin/khieu-nai", lazy: taiKhiMo(() => import("@/pages/admin/ComplaintResolutionPage"), "ComplaintResolutionPage") },
              { path: "admin/giam-sat", lazy: taiKhiMo(() => import("@/pages/admin/ActivityMonitoringPage"), "ActivityMonitoringPage") },
            ],
          },
        ],
      },
    ],
  },

  // Trang thanh toán của cổng [MÔ PHỎNG]; backend chỉ phục vụ khi chạy cổng mô phỏng.
  {
    path: "mo-phong-cong-thanh-toan/pay/:maPhienCong",
    lazy: taiKhiMo(() => import("@/pages/public/SimulatedCheckoutPage"), "SimulatedCheckoutPage"),
  },

  // 4. Các trang lỗi (403, 404)
  { path: "403", element: <ForbiddenPage /> },
  { path: "*", element: <NotFoundPage /> },
]);
