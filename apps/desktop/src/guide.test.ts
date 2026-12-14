import { describe, expect, it } from "vitest";
import { GUIDE, pickLang, type Lang, type PhoneGuide } from "./guide";

const LANGS: Lang[] = ["pt", "en"];
const PHONES = ["iphone", "android"] as const;
const BLOCKS = ["requirements", "install", "connect", "permissions"] as const;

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
  it("both languages define every block with at least one step", () => {
    for (const lang of LANGS) for (const phone of PHONES) for (const block of BLOCKS) {
      expect(GUIDE[lang][phone][block].title, `${lang}.${phone}.${block}.title`).not.toBe("");
      expect(GUIDE[lang][phone][block].steps.length, `${lang}.${phone}.${block}`).toBeGreaterThan(0);
    }
  });

  it("pt and en have the same number of steps per block", () => {
    for (const phone of PHONES) for (const block of BLOCKS) {
      expect(GUIDE.pt[phone][block].steps.length, `${phone}.${block}`).toBe(GUIDE.en[phone][block].steps.length);
    }
  });

  it("permission blocks mention the right permissions", () => {
    const text = (g: PhoneGuide) => g.permissions.steps.join(" ").toLowerCase();
    const camera = { pt: "câmera", en: "camera" };
    const network = { pt: "rede local", en: "local network" };
    for (const lang of LANGS) {
      expect(text(GUIDE[lang].iphone)).toContain(camera[lang]);
      expect(text(GUIDE[lang].android)).toContain(camera[lang]);
      expect(text(GUIDE[lang].iphone)).toContain(network[lang]);
    }
  });

  it("no step is empty or longer than 160 chars", () => {
    for (const lang of LANGS) for (const phone of PHONES) for (const block of BLOCKS) {
      for (const step of GUIDE[lang][phone][block].steps) {
        expect(step.trim().length, `${lang}.${phone}.${block}`).toBeGreaterThan(0);
        expect(step.length, step).toBeLessThanOrEqual(160);
      }
    }
  });
});
