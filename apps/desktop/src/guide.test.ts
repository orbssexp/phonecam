import { describe, expect, it } from "vitest";
import { GUIDE, GUIDE_LINKS, pickLang, type Lang, type LinkKey, type PhoneGuide } from "./guide";

const LANGS: Lang[] = ["pt", "en"];
const PHONES = ["iphone", "android"] as const;
const STEP_BLOCKS = ["install", "connect"] as const;
const CHIP_BLOCKS = ["requirements", "permissions"] as const;
const ALL_BLOCKS = [...STEP_BLOCKS, ...CHIP_BLOCKS];

// Mirror of OPEN_URL_ALLOWLIST in src-tauri/src/lib.rs; keep in sync.
const ALLOWLIST = new Set([
  "https://sideloadly.io/",
  "https://github.com/orbssexp/phonecam/releases/latest",
  "https://apps.microsoft.com/detail/9np83lwlpz9k",
  "https://www.apple.com/itunes/",
]);

const items = (g: PhoneGuide, block: (typeof ALL_BLOCKS)[number]) =>
  block === "install" || block === "connect" ? g[block].steps : g[block].chips;

describe("pickLang", () => {
  it("maps Portuguese variants to pt", () => {
    expect(pickLang("pt")).toBe("pt");
    expect(pickLang("pt-BR")).toBe("pt");
    expect(pickLang("PT-br")).toBe("pt");
  });
  it("falls back to en", () => {
    expect(pickLang("en-US")).toBe("en");
    expect(pickLang("de")).toBe("en");
    expect(pickLang("")).toBe("en");
    expect(pickLang(undefined)).toBe("en");
  });
});

describe("guide content", () => {
  it("both languages define every block with a title and at least one item", () => {
    for (const lang of LANGS) for (const phone of PHONES) for (const block of ALL_BLOCKS) {
      expect(GUIDE[lang][phone][block].title, `${lang}.${phone}.${block}.title`).not.toBe("");
      expect(items(GUIDE[lang][phone], block).length, `${lang}.${phone}.${block}`).toBeGreaterThan(0);
    }
  });

  it("pt and en have the same items, icons, links and hint presence per block", () => {
    for (const phone of PHONES) for (const block of ALL_BLOCKS) {
      const shape = (l: Lang) =>
        items(GUIDE[l][phone], block).map((i) => ({
          icon: i.icon,
          links: "links" in i ? i.links : undefined,
          or: "or" in i ? i.or : undefined,
          hasHint: Boolean(i.hint),
        }));
      expect(shape("pt"), `${phone}.${block}`).toEqual(shape("en"));
    }
  });

  it("permission chips include camera (both phones) and local network (iPhone)", () => {
    const text = (g: PhoneGuide) => g.permissions.chips.map((c) => c.label).join(" ").toLowerCase();
    const camera = { pt: "câmera", en: "camera" };
    const network = { pt: "rede local", en: "local network" };
    for (const lang of LANGS) {
      expect(text(GUIDE[lang].iphone)).toContain(camera[lang]);
      expect(text(GUIDE[lang].android)).toContain(camera[lang]);
      expect(text(GUIDE[lang].iphone)).toContain(network[lang]);
    }
  });

  it("labels are non-empty and <= 24 chars; hints <= 60 (permission tooltips <= 100)", () => {
    for (const lang of LANGS) for (const phone of PHONES) for (const block of ALL_BLOCKS) {
      const maxHint = block === "permissions" ? 100 : 60;
      for (const it of items(GUIDE[lang][phone], block)) {
        expect(it.label.trim().length, `${lang}.${phone}.${block}`).toBeGreaterThan(0);
        expect(it.label.length, it.label).toBeLessThanOrEqual(24);
        if (it.hint !== undefined) {
          expect(it.hint.trim().length, it.hint).toBeGreaterThan(0);
          expect(it.hint.length, it.hint).toBeLessThanOrEqual(maxHint);
        }
      }
    }
  });

  it("every step link exists and has a label in both languages", () => {
    for (const lang of LANGS) {
      for (const k of Object.keys(GUIDE_LINKS) as LinkKey[]) {
        expect(GUIDE[lang].linkLabels[k].trim().length, `${lang}.${k}`).toBeGreaterThan(0);
      }
      for (const phone of PHONES) for (const block of STEP_BLOCKS) {
        for (const s of GUIDE[lang][phone][block].steps) for (const k of s.links ?? []) {
          expect(GUIDE_LINKS[k], `${lang}.${phone}.${block}.${k}`).toBeDefined();
        }
      }
    }
  });
});

describe("guide links", () => {
  it("every url is https and in the Rust allowlist", () => {
    for (const [key, url] of Object.entries(GUIDE_LINKS)) {
      expect(url.startsWith("https://"), key).toBe(true);
      expect(ALLOWLIST.has(url), key).toBe(true);
    }
  });
  it("covers the whole allowlist", () => {
    expect(new Set(Object.values(GUIDE_LINKS))).toEqual(ALLOWLIST);
  });
});
