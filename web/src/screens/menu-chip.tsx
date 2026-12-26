import { Icon } from "../icons.tsx";

/** A chip that opens a list, using the phone's own picker. */
export function MenuChip({ label, active, value, options, onSelect }: {
  label: string;
  active: boolean;
  value: string;
  options: [value: string, label: string][];
  onSelect: (value: string) => void;
}) {
  return (
    <label class={active ? "chip menu-chip active" : "chip menu-chip"}>
      {label}
      <Icon name="expand_more" size={18} />
      <select aria-label={label} value={value} onChange={(event) => onSelect(event.currentTarget.value)}>
        {options.map(([option, name]) => <option key={option} value={option}>{name}</option>)}
      </select>
    </label>
  );
}
