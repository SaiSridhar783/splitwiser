import { useState } from "preact/hooks";
import { run, useQuery } from "../engine.ts";
import { go } from "../router.ts";
import type { GroupSummary, RecurringRule } from "../types.ts";
import { Card, Confirm, Empty, ErrorBanner, IconButton, Menu, Page, say, Section, useAttempt } from "../ui.tsx";
import { RecurringRow } from "./plan-rows.tsx";

const NEW = "/expense/new?recurring=1";

export function Recurring() {
  const rules = useQuery<RecurringRule[]>("list_recurring");
  const groups = useQuery<GroupSummary[]>("list_groups", { include_archived: true });
  const [stopping, setStopping] = useState<RecurringRule | null>(null);
  const { error, attempt, dismiss } = useAttempt();
  const groupNames = new Map(groups.map(({ group }) => [group.id, group.name]));
  const sorted = rules.toSorted((a, b) => a.next_due_date.localeCompare(b.next_due_date));

  const toggle = (rule: RecurringRule) =>
    attempt(() => {
      run("update_recurring", { id: rule.id, active: !rule.active });
      say(`${rule.description} ${rule.active ? "paused" : "resumed"}`);
    });

  return (
    <Page title="Recurring bills" actions={<IconButton icon="add" label="Add recurring bill" href={NEW} />}>
      <ErrorBanner message={error} onDismiss={dismiss} />
      {rules.length === 0 && (
        <Empty
          icon="repeat" title="Bills that add themselves"
          subtitle="Rent, internet, a shared subscription: set it up once and it is split again every time it comes due."
          action={{ label: "Add a recurring bill", onClick: () => go(NEW) }}
        />
      )}
      {([["Active", true], ["Paused", false]] as const).map(([title, active]) => {
        const shown = sorted.filter((rule) => rule.active === active);
        return shown.length > 0 && (
          <Section key={title} title={title}>
            <Card>
              {shown.map((rule) => (
                <RecurringRow
                  key={rule.id} rule={rule} showFrequency context={rule.group_id && groupNames.get(rule.group_id)}
                  menu={
                    <Menu label={`Options for ${rule.description}`} items={[
                      { label: active ? "Pause" : "Resume", onClick: () => toggle(rule) },
                      { label: "Stop repeating", onClick: () => setStopping(rule) },
                    ]} />
                  }
                />
              ))}
            </Card>
          </Section>
        );
      })}
      {stopping && (
        <Confirm
          title={`Stop repeating ${stopping.description}?`} message="Expenses it has already added stay where they are."
          confirm="Stop repeating" onClose={() => setStopping(null)}
          onConfirm={() => {
            attempt(() => {
              run("delete_recurring", { id: stopping.id });
              say(`${stopping.description} will no longer repeat`);
            });
            setStopping(null);
          }}
        />
      )}
    </Page>
  );
}
