import type { Category, GroupType } from "./types.ts";
import { icons } from "./icons.macro.ts" with { type: "macro" };

const drawings = icons(
  "account_balance", "account_balance_wallet", "account_circle", "add", "arrow_back", "archive", "arrow_forward", "bar_chart", "bolt", "calendar_today", "card_giftcard", "category",
  "celebration", "chat_bubble_outline", "check", "close", "cloud_done", "cloud_off", "cloud_sync", "content_copy", "credit_card", "currency_exchange", "delete",
  "delete_forever", "directions_car", "edit", "error_outline", "expand_less", "expand_more", "favorite", "file_download",
  "file_upload", "filter_list", "flight", "group_add", "groups", "history", "home", "hotel", "image", "insights", "ios_share",
  "keyboard_arrow_left", "keyboard_arrow_right", "local_gas_station", "local_hospital", "login", "logout", "more_horiz", "more_vert", "movie", "notes",
  "notifications_active", "payments", "people", "person_add", "phone_android", "photo_camera", "photo_library", "pie_chart", "qr_code_2", "receipt_long", "remove", "repeat",
  "restaurant", "restore_from_trash", "school", "science", "search", "search_off", "send", "share", "shield", "shopping_bag",
  "shopping_cart", "subscriptions", "swap_horiz", "sync", "wifi",
);

export type IconName = keyof typeof drawings;

/** Decorative: whatever it sits on carries the words. */
export function Icon({ name, size = 24 }: { name: IconName; size?: number }) {
  return (
    <svg
      class="icon" viewBox="0 0 24 24" width={size} height={size} aria-hidden="true"
      dangerouslySetInnerHTML={{ __html: drawings[name]! }}
    />
  );
}

export const categories: Record<Category, { label: string; icon: IconName; color: string }> = {
  general: { label: "General", icon: "receipt_long", color: "#64748B" },
  groceries: { label: "Groceries", icon: "shopping_cart", color: "#16A34A" },
  dining: { label: "Dining", icon: "restaurant", color: "#EA580C" },
  rent: { label: "Rent", icon: "home", color: "#4F46E5" },
  utilities: { label: "Utilities", icon: "bolt", color: "#CA8A04" },
  internet: { label: "Internet", icon: "wifi", color: "#0284C7" },
  transportation: { label: "Transport", icon: "directions_car", color: "#2563EB" },
  fuel: { label: "Fuel", icon: "local_gas_station", color: "#DC2626" },
  flight: { label: "Flight", icon: "flight", color: "#0891B2" },
  hotel: { label: "Hotel", icon: "hotel", color: "#7C3AED" },
  entertainment: { label: "Fun", icon: "celebration", color: "#DB2777" },
  movies: { label: "Movies", icon: "movie", color: "#9333EA" },
  shopping: { label: "Shopping", icon: "shopping_bag", color: "#E11D48" },
  healthcare: { label: "Health", icon: "local_hospital", color: "#DC2626" },
  insurance: { label: "Insurance", icon: "shield", color: "#0F766E" },
  gifts: { label: "Gifts", icon: "card_giftcard", color: "#C026D3" },
  subscriptions: { label: "Subscriptions", icon: "subscriptions", color: "#4F46E5" },
  education: { label: "Education", icon: "school", color: "#0369A1" },
};
export const allCategories = Object.keys(categories) as Category[];

export const groupTypes: Record<GroupType, { label: string; icon: IconName }> = {
  trip: { label: "Trip", icon: "flight" },
  home: { label: "Home", icon: "home" },
  couple: { label: "Couple", icon: "favorite" },
  other: { label: "Other", icon: "category" },
};

const GROUP_COLORS = ["#0E8F73", "#E0562A", "#4F5BD5", "#B83B7E", "#2479C7", "#B7791F"];
/** Comes from the id, so a shared group has the same colour for everyone in it. */
export const groupColor = (id: string) =>
  GROUP_COLORS[[...id].reduce((sum, letter) => sum + letter.charCodeAt(0), 0) % GROUP_COLORS.length]!;
