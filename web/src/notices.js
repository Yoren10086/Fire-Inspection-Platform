const dates = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
});

export const noticeDate = value => value ? dates.format(new Date(value)) : '—';

const samples = {
  hero: '/images/overview-fire.webp',
  door: '/samples/door.webp',
  lighting: '/samples/lighting.webp',
  aisle: '/samples/aisle.webp',
};

export const sampleUrl = photo => samples[photo];
