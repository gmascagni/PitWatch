(() => {
  "use strict";

  const root = document.documentElement;
  const themeBtn = document.getElementById("theme-toggle");
  const themeLabel = document.getElementById("theme-toggle-label");
  const video = document.getElementById("walkthrough-video");
  const chapterBtns = Array.from(document.querySelectorAll("[data-chapter-start]"));
  const clipButtons = Array.from(document.querySelectorAll("[data-watch-clip]"));
  const inspectButtons = Array.from(document.querySelectorAll("[data-inspect-src]"));

  // --- Theme toggle (Night Smoke <-> Daylight Outdoor) ---
  function applyTheme(mode) {
    root.setAttribute("data-theme", mode);
    if (themeLabel && themeBtn) {
      const isDark = mode === "dark";
      themeLabel.textContent = isDark ? "Daylight Outdoor" : "Night Smoke";
      themeBtn.setAttribute("aria-pressed", String(!isDark));
    }
    try {
      localStorage.setItem("pitwatch_theme", mode);
    } catch (_) {
      /* ignore storage access restrictions */
    }
  }

  let initialTheme = "dark";
  try {
    const saved = localStorage.getItem("pitwatch_theme");
    if (saved === "light" || saved === "dark") {
      initialTheme = saved;
    } else if (window.matchMedia && window.matchMedia("(prefers-color-scheme: light)").matches) {
      initialTheme = "light";
    }
  } catch (_) {}
  applyTheme(initialTheme);

  if (themeBtn) {
    themeBtn.addEventListener("click", () => {
      const next = root.getAttribute("data-theme") === "dark" ? "light" : "dark";
      applyTheme(next);
    });
  }

  // --- Interactive Walkthrough Chapters ---
  function jumpToTime(seconds) {
    if (!video) return;
    const target = Math.max(0, Number(seconds) || 0);
    const performSeek = () => {
      try {
        video.currentTime = target;
      } catch (_) {}
      const playPromise = video.play();
      if (playPromise && typeof playPromise.catch === "function") {
        playPromise.catch(() => {});
      }
    };
    if (video.readyState >= 1) {
      performSeek();
    } else {
      video.addEventListener("loadedmetadata", performSeek, { once: true });
      video.load();
    }
  }

  function updateActiveChapter() {
    if (!video || !chapterBtns.length) return;
    const t = video.currentTime || 0;
    let activeBtn = chapterBtns[0];
    for (const btn of chapterBtns) {
      const start = Number(btn.getAttribute("data-chapter-start")) || 0;
      if (t + 0.15 >= start) {
        activeBtn = btn;
      }
    }
    for (const btn of chapterBtns) {
      const isActive = btn === activeBtn;
      btn.setAttribute("aria-pressed", String(isActive));
      btn.classList.toggle("is-active", isActive);
    }
  }

  chapterBtns.forEach((btn) => {
    btn.addEventListener("click", () => {
      jumpToTime(btn.getAttribute("data-chapter-start"));
    });
  });

  if (video) {
    video.addEventListener("timeupdate", updateActiveChapter);
    video.addEventListener("seeked", updateActiveChapter);
  }

  clipButtons.forEach((btn) => {
    btn.addEventListener("click", () => {
      const sec = btn.getAttribute("data-watch-clip");
      const heroEl = document.getElementById("walkthrough");
      if (heroEl) {
        heroEl.scrollIntoView({ behavior: "smooth", block: "start" });
      }
      jumpToTime(sec);
    });
  });

  // --- Native <dialog> Lightbox with Top-Layer Exit + Safari Fallbacks ---
  const dialog = document.getElementById("screen-lightbox");
  const lightboxImg = document.getElementById("lightbox-img");
  const lightboxTitle = document.getElementById("lightbox-title");
  const lightboxCaption = document.getElementById("lightbox-caption");
  const closeBtn = document.getElementById("lightbox-close");

  function canTransitionDisplay() {
    return (
      typeof CSS !== "undefined" &&
      typeof CSS.supports === "function" &&
      CSS.supports("transition-behavior", "allow-discrete") &&
      typeof CSSStartingStyleRule !== "undefined"
    );
  }

  const supportsDiscreteTopLayer = canTransitionDisplay();
  let lastOpener = null;

  function openLightbox(src, title, caption, opener) {
    if (!dialog || !lightboxImg || !lightboxTitle || !lightboxCaption) return;
    lastOpener = opener || document.activeElement;
    dialog.removeAttribute("data-closing");
    lightboxImg.src = src;
    lightboxImg.alt = title;
    lightboxTitle.textContent = title;
    lightboxCaption.textContent = caption;
    if (!dialog.open) {
      dialog.showModal();
    }
  }

  function closeLightbox() {
    if (!dialog || !dialog.open) return;
    const reduced = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (supportsDiscreteTopLayer || reduced) {
      dialog.close();
      return;
    }
    if (dialog.hasAttribute("data-closing")) return;
    dialog.setAttribute("data-closing", "");
    let finished = false;
    const finishClose = () => {
      if (finished) return;
      finished = true;
      dialog.removeAttribute("data-closing");
      if (dialog.open) dialog.close();
    };
    dialog.addEventListener("transitionend", finishClose, { once: true });
    window.setTimeout(finishClose, 280);
  }

  inspectButtons.forEach((btn) => {
    btn.addEventListener("click", () => {
      openLightbox(
        btn.getAttribute("data-inspect-src"),
        btn.getAttribute("data-inspect-title"),
        btn.getAttribute("data-inspect-caption"),
        btn
      );
    });
  });

  if (closeBtn) {
    closeBtn.addEventListener("click", closeLightbox);
  }

  if (dialog) {
    dialog.addEventListener("cancel", (e) => {
      if (!supportsDiscreteTopLayer) {
        e.preventDefault();
        closeLightbox();
      }
    });

    if (!("closedBy" in HTMLDialogElement.prototype)) {
      dialog.addEventListener("click", (e) => {
        if (!dialog.open) return;
        const rect = dialog.getBoundingClientRect();
        const outside =
          e.clientX < rect.left ||
          e.clientX > rect.right ||
          e.clientY < rect.top ||
          e.clientY > rect.bottom;
        if (outside) {
          closeLightbox();
        }
      });
    }

    dialog.addEventListener("close", () => {
      dialog.removeAttribute("data-closing");
      if (lastOpener && typeof lastOpener.focus === "function") {
        lastOpener.focus();
      }
    });
  }

  // --- Copy SHA-256 Button ---
  const copyHashBtn = document.getElementById("copy-sha256");
  const hashCode = document.getElementById("apk-sha256");
  if (copyHashBtn && hashCode) {
    copyHashBtn.addEventListener("click", async () => {
      const value = hashCode.textContent.trim();
      try {
        await navigator.clipboard.writeText(value);
        copyHashBtn.textContent = "Copied!";
        window.setTimeout(() => {
          copyHashBtn.textContent = "Copy SHA-256";
        }, 1800);
      } catch (_) {
        copyHashBtn.textContent = "Select & Ctrl+C";
      }
    });
  }

  // --- Scroll-Driven Reveal Fallback for non-supporting browsers ---
  const supportsScrollTimeline =
    window.CSS && CSS.supports && CSS.supports("(animation-timeline: view()) and (animation-range: entry)");
  const reducedMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (!supportsScrollTimeline && !reducedMotion && "IntersectionObserver" in window) {
    const cards = Array.from(document.querySelectorAll(".reveal-card"));
    cards.forEach((el) => el.classList.add("reveal-fallback"));
    const io = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add("is-visible");
            io.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.12 }
    );
    cards.forEach((el) => io.observe(el));
  }
})();
