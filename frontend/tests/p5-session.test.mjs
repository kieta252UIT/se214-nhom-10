import assert from "node:assert/strict";
import test from "node:test";
import { createServer } from "vite";

test("TS1-015: giữ phiên qua lỗi mạng, xóa phiên khi server xác nhận 401", async () => {
  const vite = await createServer({
    server: { middlewareMode: true, hmr: false, watch: null },
    optimizeDeps: { noDiscovery: true, include: [] },
    appType: "custom",
  });
  try {
    const { useAuthStore } = await vite.ssrLoadModule("/src/stores/useAuthStore.ts");
    const { default: api } = await vite.ssrLoadModule("/src/services/api.ts");
    const user = { id: "p5-user", vaiTro: "NGUOI_DUNG" };
    useAuthStore.getState().setAuth(user);
    for (const status of [null, 503, 200, 401]) {
      api.defaults.adapter = async (config) => {
        assert.equal(config.url, "/me");
        if (status === 200) return { data: { ...user, hoTen: "P5" }, status, config, headers: {} };
        const error = new Error("Lỗi thử nghiệm");
        error.config = config;
        if (status) error.response = { status, data: {} };
        throw error;
      };
      await useAuthStore.getState().checkSession();
      const state = useAuthStore.getState();
      assert.equal(state.isLoading, false);
      assert.equal(state.isAuthenticated, status !== 401, String(status ?? "offline"));
      assert.equal(state.user?.id, status === 401 ? undefined : user.id);
      if (status === 200) assert.equal(state.user.hoTen, "P5");
    }
  } finally {
    await vite.close();
  }
});
