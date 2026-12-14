import { useState } from "react";
import { setSettings } from "@/ipc";
import { ANDROID_AVAILABLE, GUIDE, pickLang, type GuideBlock } from "@/guide";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";

function Block({ block }: { block: GuideBlock }) {
  return (
    <section className="flex flex-col gap-1.5">
      <h3 className="font-mono text-[11px] uppercase tracking-[0.14em] text-muted-foreground">{block.title}</h3>
      <ol className="flex list-decimal flex-col gap-1 pl-5 text-[13px] leading-snug marker:text-muted-foreground">
        {block.steps.map((s) => (
          <li key={s}>{s}</li>
        ))}
      </ol>
    </section>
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
      <DialogContent closeLabel={g.close}>
        <DialogTitle>{g.title}</DialogTitle>
        <DialogDescription className="text-[12px] text-muted-foreground">{g.pcNote}</DialogDescription>
        <Tabs defaultValue="iphone" className="flex min-h-0 flex-col">
          <TabsList>
            <TabsTrigger value="iphone">iPhone</TabsTrigger>
            <TabsTrigger value="android">Android</TabsTrigger>
          </TabsList>
          <TabsContent value="iphone" className="flex flex-col gap-4">
            <Block block={g.iphone.requirements} />
            <Block block={g.iphone.install} />
            <Block block={g.iphone.connect} />
            <Block block={g.iphone.permissions} />
          </TabsContent>
          <TabsContent value="android" className="flex flex-col gap-4">
            {!ANDROID_AVAILABLE && <p className="text-[13px] text-foreground">{g.comingSoon}</p>}
            <Block block={g.android.requirements} />
            {ANDROID_AVAILABLE && <Block block={g.android.install} />}
            {ANDROID_AVAILABLE && <Block block={g.android.connect} />}
            <Block block={g.android.permissions} />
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
