export const formatCode = (code: string) => code.match(/.{1,6}/g)!.join("-");

/**
 * Opens the group's join page: in the Android app if it is installed, otherwise on the website. The code
 * comes after a #, which browsers keep to themselves, so it stays out of server logs and link previews.
 */
export const inviteLink = (code: string, site: string) => `${site}/join#${formatCode(code)}`;

export const inviteMessage = (group: string, code: string, site: string) =>
  `Join "${group}" on Splitwiser so we can all add expenses:\n${inviteLink(code, site)}`;
