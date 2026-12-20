import { useLayoutEffect, useRef } from "react";

const revealTargets = [
  ".home-section-heading", ".home-category", ".home-property", ".home-city", ".home-callout",
  ".sp-property", ".sp-recommendations > h2", ".pdp-card", ".mp-listing-card",
  ".wp-balance-card", ".wp-purchase-card", ".wp-ledger-card", ".staff-kpi-card", ".staff-card",
].join(", ");

/** Chỉ chạy một lần khi từng thẻ vào vùng nhìn, kể cả khi dữ liệu API đến sau. */
export function usePageMotion() {
  const container = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    if (!container.current || !window.IntersectionObserver || !Element.prototype.animate) return;
    const root = container.current;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)");
    const seen = new WeakSet<Element>();
    const running = new Map<Element, Animation>();

    function play(element: Element, panel: boolean, delay = 0) {
      if (reduced.matches || element.matches(":focus-within")) return;
      running.get(element)?.cancel();
      const animation = element.animate([
        { opacity: panel ? 0.25 : 0, translate: panel ? "16px 0" : "0 22px" },
        { opacity: 1, translate: "0 0" },
      ], {
        duration: panel ? 340 : 480, delay, fill: "backwards",
        easing: "cubic-bezier(.2,.75,.25,1)",
      });
      running.set(element, animation);
      animation.onfinish = animation.oncancel = () => {
        if (running.get(element) === animation) running.delete(element);
      };
    }

    const viewport = new IntersectionObserver(entries => {
      let index = 0;
      for (const entry of entries) {
        if (!entry.isIntersecting) continue;
        viewport.unobserve(entry.target);
        if (!root.contains(entry.target) || seen.has(entry.target)) continue;
        seen.add(entry.target);
        play(entry.target, false, Math.min(index++, 4) * 60);
      }
    });

    function observe(element: Element) {
      if (!seen.has(element)) viewport.observe(element);
    }

    function visit(node: Node, action: (element: Element) => void) {
      if (!(node instanceof Element)) return;
      if (node.matches(revealTargets)) action(node);
      node.querySelectorAll(revealTargets).forEach(action);
    }

    const mutations = new MutationObserver(records => {
      for (const record of records) {
        if (record.type === "attributes" && record.target instanceof Element) {
          play(record.target, true);
        } else {
          record.removedNodes.forEach(node => visit(node, element => viewport.unobserve(element)));
          record.addedNodes.forEach(node => visit(node, observe));
        }
      }
    });

    function stop() {
      viewport.disconnect();
      mutations.disconnect();
      running.forEach(animation => animation.cancel());
      running.clear();
    }

    function sync() {
      if (reduced.matches) return stop();
      visit(root, observe);
      mutations.observe(root, { childList: true, subtree: true, attributeFilter: ["data-motion-panel"] });
    }

    sync();
    reduced.addEventListener("change", sync);
    return () => {
      reduced.removeEventListener("change", sync);
      stop();
    };
  }, []);
  return container;
}
