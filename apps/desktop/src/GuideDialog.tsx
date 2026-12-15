import { Fragment, useState, type ReactNode } from "react";
import {
  BadgeCheck,
  Battery,
  Bell,
  Camera,
  ChevronRight,
  Clock,
  Download,
  ExternalLink,
  Network,
  QrCode,
  ScanLine,
  ShieldCheck,
  Smartphone,
  Usb,
  Wifi,
  Wrench,
  type LucideIcon,
} from "lucide-react";
import { openUrl, setSettings } from "@/ipc";
import {
  ANDROID_AVAILABLE,
  GUIDE,
  GUIDE_LINKS,
  pickLang,
  type Chip,
  type Guide,
  type GuideIcon,
  type PhoneGuide,
  type Step,
} from "@/guide";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";

const ICONS: Record<GuideIcon, LucideIcon> = {
  smartphone: Smartphone,
  wifi: Wifi,
  usb: Usb,
  scan: ScanLine,
  download: Download,
  clock: Clock,
  shield: ShieldCheck,
  camera: Camera,
  network: Network,
  bell: Bell,
  battery: Battery,
  developer: Wrench,
  trust: BadgeCheck,
};

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-2">
      <h3 className="font-mono text-[11px] uppercase tracking-[0.14em] text-muted-foreground">{title}</h3>
      {children}
    </section>
  );
}

function Tile({ icon }: { icon: GuideIcon }) {
  const Icon = ICONS[icon];
  return (
    <span className="flex size-8 shrink-0 items-center justify-center rounded-md bg-accent text-foreground">
      <Icon className="size-4" aria-hidden />
    </span>
  );
}

function ChipRow({ chips, orLabel }: { chips: Chip[]; orLabel: string }) {
  return (
    <div className="flex flex-wrap items-center gap-2">
      {chips.map((c) => (
        <Fragment key={c.label}>
          {c.or && <span className="font-mono text-[10px] uppercase text-muted-foreground">{orLabel}</span>}
          <span
            title={c.hint}
            className="flex items-center gap-2 rounded-md border border-border bg-white/[0.03] py-1 pl-1 pr-3 text-[12px]"
          >
            <Tile icon={c.icon} />
            {c.label}
          </span>
        </Fragment>
      ))}
    </div>
  );
}

function StepCards({ steps, g }: { steps: Step[]; g: Guide }) {
  return (
    <div className="flex flex-wrap items-stretch gap-y-2">
      {steps.map((s, i) => (
        <Fragment key={s.label}>
          {i > 0 && <ChevronRight className="mx-1 size-4 shrink-0 self-center text-muted-foreground" aria-hidden />}
          <div className="flex w-[176px] flex-col gap-2 rounded-md border border-border bg-white/[0.03] p-2.5">
            <div className="flex items-center gap-2">
              <Tile icon={s.icon} />
              <span className="text-[13px] font-medium leading-tight">{s.label}</span>
            </div>
            {s.hint && <p className="text-[11px] leading-snug text-muted-foreground">{s.hint}</p>}
            {s.links && (
              <div className="mt-auto flex flex-wrap gap-1.5">
                {s.links.map((k) => (
                  <Button
                    key={k}
                    variant="outline"
                    size="sm"
                    className="px-2 text-[12px]"
                    onClick={() => void openUrl(GUIDE_LINKS[k])}
                  >
                    {k === "ipa" || k === "apk" ? <Download /> : <ExternalLink />}
                    {g.linkLabels[k]}
                  </Button>
                ))}
              </div>
            )}
          </div>
        </Fragment>
      ))}
    </div>
  );
}

/** Phone pointing at a QR code, drawn with lucide icons only. */
function QrIllustration() {
  return (
    <div
      className="flex shrink-0 items-center gap-2 self-start rounded-md border border-border bg-white/[0.03] px-3 py-3 text-muted-foreground"
      aria-hidden
    >
      <span className="relative flex size-12 items-center justify-center rounded-md bg-accent text-foreground">
        <Smartphone className="size-8" />
        <ScanLine className="absolute size-4" />
      </span>
      <ChevronRight className="size-4" />
      <QrCode className="size-12 text-foreground" />
    </div>
  );
}

function Phone({ p, g, showInstall }: { p: PhoneGuide; g: Guide; showInstall: boolean }) {
  return (
    <>
      <Section title={p.requirements.title}>
        <ChipRow chips={p.requirements.chips} orLabel={g.or} />
      </Section>
      {showInstall && (
        <Section title={p.install.title}>
          <StepCards steps={p.install.steps} g={g} />
        </Section>
      )}
      {showInstall && (
        <Section title={p.connect.title}>
          <div className="flex flex-wrap items-start gap-3">
            <QrIllustration />
            <StepCards steps={p.connect.steps} g={g} />
          </div>
        </Section>
      )}
      <Section title={p.permissions.title}>
        <ChipRow chips={p.permissions.chips} orLabel={g.or} />
      </Section>
    </>
  );
}

export function GuideDialog(props: {
  open: boolean;
  onOpenChange(open: boolean): void;
  autoOpened: boolean;
}) {
  const { open, onOpenChange, autoOpened } = props;
  const g = GUIDE[pickLang(typeof navigator === "undefined" ? undefined : navigator.language)];
  const [dontShow, setDontShow] = useState(true);

  const handleOpenChange = (next: boolean) => {
    if (!next && autoOpened && dontShow) void setSettings({ guide_seen: true });
    onOpenChange(next);
  };

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <DialogContent closeLabel={g.close} className="w-[min(840px,calc(100vw-32px))]">
        <DialogTitle>{g.title}</DialogTitle>
        <DialogDescription className="text-[12px] text-muted-foreground">{g.pcNote}</DialogDescription>
        <Tabs defaultValue="iphone" className="flex min-h-0 flex-col">
          <TabsList>
            <TabsTrigger value="iphone">iPhone</TabsTrigger>
            <TabsTrigger value="android">Android</TabsTrigger>
          </TabsList>
          <TabsContent value="iphone" className="flex flex-col gap-4">
            <Phone p={g.iphone} g={g} showInstall />
          </TabsContent>
          <TabsContent value="android" className="flex flex-col gap-4">
            {!ANDROID_AVAILABLE && <p className="text-[13px] text-foreground">{g.comingSoon}</p>}
            <Phone p={g.android} g={g} showInstall={ANDROID_AVAILABLE} />
          </TabsContent>
        </Tabs>
        <div className="flex items-center justify-between gap-3 border-t border-border pt-3">
          {autoOpened ? (
            <label className="flex items-center gap-2 text-[12px] text-muted-foreground">
              <input
                type="checkbox"
                className="size-3.5 accent-white"
                checked={dontShow}
                onChange={(e) => setDontShow(e.target.checked)}
              />
              {g.dontShowAgain}
            </label>
          ) : (
            <span />
          )}
          <Button variant="outline" className="h-8 px-3" onClick={() => handleOpenChange(false)}>
            {g.close}
          </Button>
        </div>
      </DialogContent>
    </Dialog>
  );
}
