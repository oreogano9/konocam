export function compareGalleryItems(left, right) {
  const date = item => Number.isFinite(Number(item?.capturedAt ?? item?.orderAt ?? item?.createdAt)) ? Number(item.capturedAt ?? item.orderAt ?? item.createdAt) : 0;
  const delta = date(right) - date(left);
  if (delta) return delta;
  const key = item => String(item?.id || item?.fileUrl || item?.filename || '');
  const a = key(left), b = key(right);
  return a < b ? -1 : a > b ? 1 : 0;
}

export function galleryItemOffset(item) {
  const value = item?.galleryOffset;
  return value != null && value !== '' && Number.isInteger(Number(value)) && Number(value) >= 0
    ? Number(value) : null;
}
