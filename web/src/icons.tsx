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

export const categories: Record<Category, { label: string; icon: IconName }> = {
  general: { label: "General", icon: "receipt_long" },
  groceries: { label: "Groceries", icon: "shopping_cart" },
  dining: { label: "Dining", icon: "restaurant" },
  rent: { label: "Rent", icon: "home" },
  utilities: { label: "Utilities", icon: "bolt" },
  internet: { label: "Internet", icon: "wifi" },
  transportation: { label: "Transport", icon: "directions_car" },
  fuel: { label: "Fuel", icon: "local_gas_station" },
  flight: { label: "Flight", icon: "flight" },
  hotel: { label: "Hotel", icon: "hotel" },
  entertainment: { label: "Fun", icon: "celebration" },
  movies: { label: "Movies", icon: "movie" },
  shopping: { label: "Shopping", icon: "shopping_bag" },
  healthcare: { label: "Health", icon: "local_hospital" },
  insurance: { label: "Insurance", icon: "shield" },
  gifts: { label: "Gifts", icon: "card_giftcard" },
  subscriptions: { label: "Subscriptions", icon: "subscriptions" },
  education: { label: "Education", icon: "school" },
};
export const allCategories = Object.keys(categories) as Category[];

export const groupTypes: Record<GroupType, { label: string; icon: IconName }> = {
  trip: { label: "Trip", icon: "flight" },
  home: { label: "Home", icon: "home" },
  couple: { label: "Couple", icon: "favorite" },
  other: { label: "Other", icon: "category" },
};
