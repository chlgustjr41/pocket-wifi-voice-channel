import type { ReactNode } from 'react';

function make(path: ReactNode) {
  return function Icon({ size = 24 }: { size?: number }) {
    return (
      <svg
        className="icon"
        width={size}
        height={size}
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden="true"
        focusable="false"
      >
        {path}
      </svg>
    );
  };
}

export const IconUsers = make(<><circle cx="9" cy="8" r="3.5" /><path d="M2.5 20c.6-3.5 3.2-5.5 6.5-5.5s5.9 2 6.5 5.5" /><path d="M16 4.7a3.5 3.5 0 0 1 0 6.6M18 14.8c2 .6 3.2 2.4 3.5 5.2" /></>);
export const IconChat = make(<path d="M4 5h16v11H9l-5 4z" />);
export const IconMusic = make(<><path d="M9 18V5l11-2v13" /><circle cx="6.5" cy="18" r="2.5" /><circle cx="17.5" cy="16" r="2.5" /></>);
export const IconPlug = make(<><path d="M9 3v5M15 3v5M6 8h12v3a6 6 0 0 1-12 0z" /><path d="M12 17v4" /></>);
export const IconSettings = make(<><circle cx="12" cy="12" r="3" /><path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1" /></>);
export const IconCopy = make(<><rect x="9" y="9" width="11" height="11" rx="2" /><path d="M5 15V6a2 2 0 0 1 2-2h8" /></>);
export const IconCheck = make(<path d="M4 12.5 9.5 18 20 6.5" />);
export const IconDownload = make(<path d="M12 3v12M7 10.5l5 5 5-5M4 20h16" />);
export const IconUpload = make(<path d="M12 16V4M7 8.5l5-5 5 5M4 20h16" />);
export const IconClose = make(<path d="M5 5l14 14M19 5 5 19" />);
export const IconUp = make(<path d="M6 15l6-6 6 6" />);
export const IconDown = make(<path d="M6 9l6 6 6-6" />);
export const IconSearch = make(<><circle cx="10.5" cy="10.5" r="6.5" /><path d="M15.5 15.5 21 21" /></>);
export const IconSend = make(<path d="M4 12 20 4l-5 16-3.5-6.5z" />);
export const IconFlag = make(<path d="M5 22V4h13l-3 4 3 4H5" />);
export const IconAlert = make(<><path d="M12 3 2.5 20h19z" /><path d="M12 10v4.5M12 17.5v.5" /></>);
export const IconInfo = make(<><circle cx="12" cy="12" r="9" /><path d="M12 11v6M12 7.5v.5" /></>);
export const IconPhone = make(<><rect x="7" y="2.5" width="10" height="19" rx="2.5" /><path d="M11 18.5h2" /></>);
export const IconComputer = make(<><rect x="3" y="4" width="18" height="12" rx="2" /><path d="M8 20h8M12 16v4" /></>);
export const IconHost = make(<path d="M3 8l4.5 4L12 5l4.5 7L21 8l-2 11H5z" />);
export const IconDisc = make(<><circle cx="12" cy="12" r="9" /><circle cx="12" cy="12" r="2.5" /></>);
export const IconGlobe = make(<><circle cx="12" cy="12" r="9" /><path d="M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18" /></>);
export const IconHash = make(<path d="M9 4 7 20M17 4l-2 16M4 9h16M3.5 15h16" />);
export const IconHeadphones = make(<><path d="M4 15v-3a8 8 0 0 1 16 0v3" /><rect x="3" y="14" width="4" height="7" rx="1.5" /><rect x="17" y="14" width="4" height="7" rx="1.5" /></>);
export const IconDeafened = make(<><path d="M4 15v-3a8 8 0 0 1 12-6.9M20 12v3" /><rect x="3" y="14" width="4" height="7" rx="1.5" /><rect x="17" y="14" width="4" height="7" rx="1.5" /><path d="M3 3l18 18" /></>);
export const IconMicOff = make(<><rect x="9" y="3" width="6" height="11" rx="3" /><path d="M5 11a7 7 0 0 0 11.5 5.3M19 11a7 7 0 0 1-.4 2.3M12 18v3" /><path d="M3 3l18 18" /></>);
export const IconMic = make(<><rect x="9" y="3" width="6" height="11" rx="3" /><path d="M5 11a7 7 0 0 0 14 0M12 18v3" /></>);
export const IconBattery = make(<><rect x="2.5" y="7" width="16" height="10" rx="2" /><path d="M21.5 11v2" /></>);
export const IconSignal = make(<path d="M4 20v-3M9 20v-7M14 20v-11M19 20V4" />);
export const IconPlay = make(<path d="M7 4.5v15l12-7.5z" />);
export const IconPause = make(<path d="M8 5v14M16 5v14" />);
export const IconNext = make(<path d="M5 5v14l10-7zM19 5v14" />);
export const IconPrev = make(<path d="M19 5v14L9 12zM5 5v14" />);
export const IconShuffle = make(<path d="M3 7h3.5c5 0 6 10 11 10H21M3 17h3.5c1.8 0 3-1.3 4-2.8M21 7h-3.5c-1.8 0-3 1.3-4 2.8M18.5 4 21 7l-2.5 3M18.5 14l2.5 3-2.5 3" />);
export const IconRepeat = make(<path d="M4 11V9a3 3 0 0 1 3-3h13M17 3l3 3-3 3M20 13v2a3 3 0 0 1-3 3H4M7 21l-3-3 3-3" />);
export const IconVolume = make(<><path d="M4 9.5v5h4l5 4v-13l-5 4z" /><path d="M16.5 9a4 4 0 0 1 0 6M19 6.5a7.5 7.5 0 0 1 0 11" /></>);
export const IconTrash = make(<path d="M4 7h16M10 7V4h4v3M6 7l1 13h10l1-13M10 11v5M14 11v5" />);
export const IconPlus = make(<path d="M12 5v14M5 12h14" />);
export const IconWave = make(<path d="M3 12h2M7 8v8M11 4v16M15 8v8M19 10v4M21.5 12h-.5" />);

export function Logo({ size = 32 }: { size?: number }) {
  return <img className="logo" src="./icon.svg" width={size} height={size} alt="" />;
}
