import { goInstead } from "../router.ts";
import { Empty, Page } from "../ui.tsx";

export const Gone = ({ title, what }: { title: string; what: string }) => (
  <Page title={title}>
    <Empty
      icon="search" title={`${what} is not here`} subtitle="It may have been deleted, or it belongs to another browser."
      action={{ label: "Go to Groups", onClick: () => goInstead("/") }}
    />
  </Page>
);
