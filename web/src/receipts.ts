import { useEffect, useState } from "preact/hooks";

/** Receipt photos stay in this browser: they are too big for the engine's state and are never shared. */

function store<T>(mode: IDBTransactionMode, use: (photos: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    const opening = indexedDB.open("splitwiser", 1);
    opening.onupgradeneeded = () => opening.result.createObjectStore("receipts");
    opening.onerror = () => reject(opening.error);
    opening.onsuccess = () => {
      const database = opening.result;
      const transaction = database.transaction("receipts", mode);
      const request = use(transaction.objectStore("receipts"));
      transaction.oncomplete = () => { database.close(); resolve(request.result); };
      transaction.onabort = () => { database.close(); reject(transaction.error); };
    };
  });
}

const LONGEST_SIDE = 1600;

/** Keeps a smaller copy of the photo and returns what to remember it by. */
export async function saveReceipt(file: Blob): Promise<string> {
  const image = await createImageBitmap(file).catch(() => {
    throw new Error("This file is not a photo the browser can open.");
  });
  const scale = Math.min(1, LONGEST_SIDE / Math.max(image.width, image.height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.round(image.width * scale);
  canvas.height = Math.round(image.height * scale);
  canvas.getContext("2d")!.drawImage(image, 0, 0, canvas.width, canvas.height);
  const photo = await new Promise<Blob | null>((done) => canvas.toBlob(done, "image/jpeg", 0.82));
  if (!photo) throw new Error("Could not keep this photo.");
  const id = `web:${crypto.randomUUID()}`;
  await store("readwrite", (photos) => photos.put(photo, id));
  return id;
}

export const deleteReceipt = (id: string) => store("readwrite", (photos) => photos.delete(id));
export const deleteAllReceipts = () => store("readwrite", (photos) => photos.clear());

/** An address to show the photo from. Null while loading, or when it was taken on another device. */
export function useReceipt(id: string | null): string | null {
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => {
    setUrl(null);
    if (!id?.startsWith("web:")) return;
    let current: string | undefined;
    let left = false;
    store<Blob | undefined>("readonly", (photos) => photos.get(id)).then((photo) => {
      if (photo && !left) setUrl(current = URL.createObjectURL(photo));
    }, () => {});
    return () => {
      left = true;
      if (current) URL.revokeObjectURL(current);
    };
  }, [id]);
  return url;
}
