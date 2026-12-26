import { useState } from "preact/hooks";
import { howToInstall, install } from "../install.ts";
import { Button, Card, Chevron, Dialog, Row, Tile } from "../ui.tsx";

/** Offers to put the app on the Home Screen. On an iPhone that also keeps Safari from clearing its data. */
export function InstallCard() {
  const [open, setOpen] = useState(false);
  const how = howToInstall();
  if (!how) return null;
  return (
    <Card>
      <Row
        title={how === "iphone" ? "Add Splitwiser to your Home Screen" : "Install Splitwiser"}
        subtitle={
          <span class="wrap">
            {how === "iphone" ? "Do this first: Safari can clear what you enter here" : "Opens like an app, and works offline"}
          </span>
        }
        leading={<Tile icon="add_to_home_screen" />} trailing={<Chevron />}
        onClick={() => (how === "ask" ? void install() : setOpen(true))}
      />
      {open && (
        <Dialog title="Add to Home Screen" onClose={() => setOpen(false)} buttons={<Button onClick={() => setOpen(false)}>Got it</Button>}>
          <ol class="steps">
            <li>Tap the Share button in Safari, the square with an arrow pointing up.</li>
            <li>Scroll down and tap Add to Home Screen, then Add.</li>
            <li>Open Splitwiser from its new icon, and use it from there.</li>
          </ol>
          <p>
            The app on your Home Screen keeps its own data. Safari can clear a website's data when you have not opened it for
            a week.
          </p>
        </Dialog>
      )}
    </Card>
  );
}
