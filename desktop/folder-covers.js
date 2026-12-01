/* SPDX-License-Identifier: GPL-3.0-only */
(() => {
  "use strict";

  const MiB = 1024 * 1024;
  const scope = "spotify-android-folder-uri-sha256";
  const imagePath = /^covers\/[a-f0-9]{64}\.webp$/;
  const utf8 = new TextDecoder("utf-8", { fatal: true });
  const folderUri = /^(spotify:user:[^:\s]+:folder:)([a-fA-F0-9]{16})$/;
  const validBackground = value => typeof value === "string" && /^(auto|stock|#[A-F0-9]{6})$/.test(value);
  const validKey = value => typeof value === "string" && /^[a-f0-9]{64}$/.test(value);

  function requireValid(condition) {
    if (!condition) throw new Error("ZIP de capas inválido ou incompatível.");
  }

  function crc32(bytes) {
    let crc = -1;
    for (const byte of bytes) {
      crc ^= byte;
      for (let bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ (0xedb88320 & -(crc & 1));
    }
    return (crc ^ -1) >>> 0;
  }

  async function unpack(file) {
    requireValid(file.size >= 22 && file.size <= 50 * MiB);
    const bytes = new Uint8Array(await file.arrayBuffer());
    const view = new DataView(bytes.buffer);
    const u16 = offset => view.getUint16(offset, true);
    const u32 = offset => view.getUint32(offset, true);
    let end = bytes.length - 22;
    while (end >= Math.max(0, bytes.length - 65557)) {
      if (u32(end) === 0x06054b50 && end + 22 + u16(end + 20) === bytes.length) break;
      end--;
    }
    requireValid(end >= Math.max(0, bytes.length - 65557));
    const count = u16(end + 10);
    const start = u32(end + 16);
    requireValid(count >= 1 && count <= 257 && u32(end + 4) === 0
      && u16(end + 8) === count && start + u32(end + 12) === end);
    let cursor = start;
    let total = 0;
    const headers = new Map();
    for (let item = 0; item < count; item++) {
      requireValid(cursor + 46 <= end && u32(cursor) === 0x02014b50);
      const flags = u16(cursor + 8);
      const method = u16(cursor + 10);
      const checksum = u32(cursor + 16);
      const compressed = u32(cursor + 20);
      const size = u32(cursor + 24);
      const nameSize = u16(cursor + 28);
      const local = u32(cursor + 42);
      const mode = (u32(cursor + 38) >>> 16) & 0xf000;
      const next = cursor + 46 + nameSize + u16(cursor + 30) + u16(cursor + 32);
      requireValid(next <= end && u16(cursor + 34) === 0 && !(flags & ~0x080e)
        && (method === 0 || method === 8) && (mode === 0 || mode === 0x8000));
      const name = utf8.decode(bytes.subarray(cursor + 46, cursor + 46 + nameSize));
      const manifest = name === "manifest.json";
      requireValid((manifest || imagePath.test(name)) && !headers.has(name)
        && size > 0 && size <= (manifest ? 512 * 1024 : 1200 * 1024)
        && local + 30 + nameSize <= start && u32(local) === 0x04034b50
        && u16(local + 6) === flags && u16(local + 8) === method
        && u16(local + 26) === nameSize);
      const data = local + 30 + nameSize + u16(local + 28);
      requireValid(data + compressed <= start
        && utf8.decode(bytes.subarray(local + 30, local + 30 + nameSize)) === name);
      if (!manifest) total += size;
      requireValid(total <= 45 * MiB);
      headers.set(name, { data, compressed, size, method, checksum });
      cursor = next;
    }
    requireValid(cursor === end && headers.has("manifest.json"));
    return { bytes, headers };
  }

  async function readEntry(zip, name) {
    const entry = zip.headers.get(name);
    requireValid(entry);
    const input = zip.bytes.subarray(entry.data, entry.data + entry.compressed);
    let output = input;
    if (entry.method === 8) {
      const stream = new Blob([input]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
      const reader = stream.getReader();
      output = new Uint8Array(entry.size);
      let position = 0;
      try {
        while (true) {
          const { value, done } = await reader.read();
          if (done) break;
          requireValid(position + value.length <= output.length);
          output.set(value, position);
          position += value.length;
        }
        requireValid(position === output.length);
      } finally {
        await reader.cancel();
      }
    }
    requireValid(output.length === entry.size && crc32(output) === entry.checksum);
    return output;
  }

  function validateWebp(bytes) {
    const type = offset => String.fromCharCode(...bytes.subarray(offset, offset + 4));
    requireValid(bytes.length >= 25 && type(0) === "RIFF" && type(8) === "WEBP");
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    requireValid(view.getUint32(4, true) + 8 === bytes.length);
    const chunk = type(12);
    const length = view.getUint32(16, true);
    requireValid(length + 20 <= bytes.length);
    let width;
    let height;
    if (chunk === "VP8L") {
      requireValid(length >= 5 && bytes[20] === 0x2f);
      const dimensions = view.getUint32(21, true);
      width = (dimensions & 0x3fff) + 1;
      height = ((dimensions >>> 14) & 0x3fff) + 1;
    } else if (chunk === "VP8 ") {
      requireValid(length >= 10 && bytes[23] === 0x9d && bytes[24] === 1 && bytes[25] === 0x2a);
      width = view.getUint16(26, true) & 0x3fff;
      height = view.getUint16(28, true) & 0x3fff;
    } else if (chunk === "VP8X") {
      requireValid(length === 10 && !(bytes[20] & 2));
      const dimension = offset => 1 + bytes[offset] + (bytes[offset + 1] << 8) + (bytes[offset + 2] << 16);
      width = dimension(24);
      height = dimension(27);
    }
    requireValid(width > 0 && width === height && width <= 512);
  }

  async function readBackup(file, decode = createImageBitmap) {
    const zip = await unpack(file);
    const manifest = JSON.parse(utf8.decode(await readEntry(zip, "manifest.json")));
    requireValid([1, 2].includes(manifest?.schemaVersion) && manifest.idScope === scope
      && Array.isArray(manifest.entries) && manifest.entries.length === zip.headers.size - 1);
    const backgrounds = new Map();
    if (manifest.schemaVersion === 2) {
      requireValid(Array.isArray(manifest.backgrounds) && manifest.backgrounds.length <= 256);
      for (const record of manifest.backgrounds) {
        requireValid(record && validKey(record.folderId) && !backgrounds.has(record.folderId)
          && validBackground(record.background) && Object.keys(record).length === 2);
        backgrounds.set(record.folderId, record.background);
      }
    } else requireValid(!Object.hasOwn(manifest, "backgrounds"));
    const covers = new Map();
    for (const record of manifest.entries) {
      const key = record?.folderId;
      const name = record && Object.hasOwn(record, "name") ? record.name : "";
      requireValid(validKey(key)
        && !covers.has(key) && typeof name === "string" && name.length <= 200
        && record.cover === `covers/${key}.webp`);
      const bytes = await readEntry(zip, record.cover);
      validateWebp(bytes);
      const image = new Blob([bytes], { type: "image/webp" });
      const bitmap = await decode(image);
      try {
        requireValid(bitmap.width > 0 && bitmap.width === bitmap.height && bitmap.width <= 512);
      } finally {
        bitmap.close();
      }
      covers.set(key, { key, name, image });
    }
    return { covers, backgrounds };
  }

  async function writeBackup(records) {
    const encoder = new TextEncoder();
    const entries = [];
    const backgrounds = [];
    const files = [];
    let expanded = 0;
    for (const { key, image, background, name } of records) {
      requireValid(validKey(key));
      if (background !== undefined) {
        requireValid(validBackground(background));
        backgrounds.push({ folderId: key, background });
      }
      if (!image) continue;
      requireValid(image.size > 0 && image.size <= 1200 * 1024);
      expanded += image.size;
      const cover = `covers/${key}.webp`;
      entries.push({ folderId: key, name: name ?? "", cover });
      files.push([cover, new Uint8Array(await image.arrayBuffer())]);
    }
    requireValid(entries.length <= 256 && backgrounds.length <= 256 && expanded <= 45 * MiB);
    const manifest = { schemaVersion: backgrounds.length ? 2 : 1, idScope: scope, entries };
    if (backgrounds.length) manifest.backgrounds = backgrounds;
    files.unshift(["manifest.json", encoder.encode(JSON.stringify(manifest))]);

    const localFiles = [];
    const index = [];
    let offset = 0;
    let indexLength = 0;
    for (const [name, bytes] of files) {
      const filename = encoder.encode(name);
      const local = new DataView(new ArrayBuffer(30 + filename.length));
      const central = new DataView(new ArrayBuffer(46 + filename.length));
      const checksum = crc32(bytes);
      local.setUint32(0, 0x04034b50, true);
      local.setUint16(4, 20, true);
      local.setUint32(14, checksum, true);
      local.setUint32(18, bytes.length, true);
      local.setUint32(22, bytes.length, true);
      local.setUint16(26, filename.length, true);
      new Uint8Array(local.buffer).set(filename, 30);
      central.setUint32(0, 0x02014b50, true);
      central.setUint16(4, 20, true);
      central.setUint16(6, 20, true);
      central.setUint32(16, checksum, true);
      central.setUint32(20, bytes.length, true);
      central.setUint32(24, bytes.length, true);
      central.setUint16(28, filename.length, true);
      central.setUint32(42, offset, true);
      new Uint8Array(central.buffer).set(filename, 46);
      localFiles.push(local.buffer, bytes);
      index.push(central.buffer);
      offset += local.byteLength + bytes.length;
      indexLength += central.byteLength;
    }
    const end = new DataView(new ArrayBuffer(22));
    end.setUint32(0, 0x06054b50, true);
    end.setUint16(8, files.length, true);
    end.setUint16(10, files.length, true);
    end.setUint32(12, indexLength, true);
    end.setUint32(16, offset, true);
    return new Blob([...localFiles, ...index, end.buffer], { type: "application/zip" });
  }

  async function folderKey(uri) {
    const parts = uri?.length <= 1024 && folderUri.exec(uri);
    if (!parts) return null;
    const canonical = parts[1] + parts[2].toLowerCase();
    const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(canonical));
    return Array.from(new Uint8Array(digest), value => value.toString(16).padStart(2, "0")).join("");
  }

  function openDatabase() {
    return new Promise((resolve, reject) => {
      const request = indexedDB.open("spotify-folder-enhancer", 1);
      request.onupgradeneeded = () => request.result.createObjectStore("covers", { keyPath: "key" });
      request.onerror = () => reject(request.error);
      request.onsuccess = () => resolve(request.result);
    });
  }

  async function preparePhoto(file) {
    if (file.size > 20 * MiB || !["image/jpeg", "image/png", "image/webp"].includes(file.type)) {
      throw new Error("Escolha uma foto JPG, PNG ou WebP de até 20 MB.");
    }
    const bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
    const canvas = document.createElement("canvas");
    try {
      const side = Math.min(bitmap.width, bitmap.height);
      canvas.width = canvas.height = Math.min(512, side);
      const context = canvas.getContext("2d");
      context.drawImage(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2,
        side, side, 0, 0, canvas.width, canvas.height);
      const image = await new Promise(resolve => canvas.toBlob(resolve, "image/webp", 0.9));
      if (!image || image.type !== "image/webp" || image.size > 1200 * 1024) {
        throw new Error("A foto não pôde ser convertida para WebP.");
      }
      return image;
    } finally {
      bitmap.close();
    }
  }

  function transact(database, mode, action) {
    return new Promise((resolve, reject) => {
      const transaction = database.transaction("covers", mode);
      const request = action(transaction.objectStore("covers"));
      transaction.oncomplete = () => resolve(request?.result);
      transaction.onabort = () => reject(transaction.error);
      transaction.onerror = () => reject(transaction.error);
    });
  }

  function mergeRecords(store, changes) {
    for (const change of changes.values()) {
      const request = store.get(change.key);
      request.onsuccess = () => store.put({ ...request.result, ...change });
    }
  }

  function openedFolderUri(header) {
    const fiberKey = Object.keys(header).find(key => key.startsWith("__reactFiber$"));
    let fiber = fiberKey && header[fiberKey];
    let root = fiber;
    while (root?.return) root = root.return;
    if (fiber?.alternate && root?.stateNode?.current !== root) fiber = fiber.alternate;
    for (let hops = 0; fiber && hops < 25; fiber = fiber.return, hops++) {
      const props = fiber.memoizedProps;
      if (props && Object.hasOwn(props, "openedFolderIsPlayable") && Object.hasOwn(props, "folderUri")) {
        return folderUri.test(props.folderUri) ? props.folderUri : null;
      }
    }
    return null;
  }

  async function automaticColor(image) {
    const bitmap = await createImageBitmap(image);
    try {
      const canvas = document.createElement("canvas");
      canvas.width = canvas.height = 16;
      const context = canvas.getContext("2d", { willReadFrequently: true });
      context.drawImage(bitmap, 0, 0, 16, 16);
      const { data } = context.getImageData(0, 0, 16, 16);
      const total = [0, 0, 0];
      let weights = 0;
      for (let i = 0; i < data.length; i += 4) {
        const rgb = [data[i], data[i + 1], data[i + 2]];
        const high = Math.max(...rgb);
        const saturation = high ? (high - Math.min(...rgb)) / high : 0;
        const weight = data[i + 3] / 255 * (.2 + saturation) * (.2 + high / 255);
        for (let channel = 0; channel < 3; channel++) total[channel] += rgb[channel] * weight;
        weights += weight;
      }
      return weights ? total.map(value => Math.round(value / weights)) : [72, 72, 72];
    } finally {
      bitmap.close();
    }
  }

  async function start() {
    const api = globalThis.Spicetify;
    if (!api?.Menu || !api.PopupModal) {
      setTimeout(start, 300);
      return;
    }
    const database = await openDatabase();
    let covers = new Map();
    let records = new Map();
    let gradients = new Map();
    const decorated = new Set();
    let frame = 0;
    let revision = 0;
    const rendered = new Map();
    const listArtwork = ".main-yourLibraryX-rowCover, .Avo4EFdgoNTfpkWOMSfB";
    const listTitles = '[id^="listrow-title-spotify:user:"]';
    const gridTitles = '[aria-labelledby^="card-title-spotify:user:"], [id^="card-title-spotify:user:"]';

    function gradientFor(key) {
      if (gradients.has(key)) return gradients.get(key);
      const record = records.get(key);
      const background = record?.background ?? "auto";
      const color = background === "stock" ? null
        : background === "auto" ? record?.image && automaticColor(record.image)
        : background.slice(1).match(/../g).map(value => parseInt(value, 16));
      const gradient = Promise.resolve(color).then(rgb => rgb && `linear-gradient(rgb(${rgb.map(value =>
        Math.floor(value * .42)).join(" ")}) 0%, #121212 100%)`);
      gradients.set(key, gradient);
      return gradient;
    }

    async function renderBackgrounds() {
      const headers = [...document.querySelectorAll(".main-yourLibraryX-header")];
      const appearances = await Promise.all(headers.map(async header => {
        const uri = openedFolderUri(header);
        const key = await folderKey(uri);
        const gradient = key && await gradientFor(key);
        return { header, uri, gradient };
      }));
      return appearances.filter(({ header, uri, gradient }) => gradient && header.isConnected
        && openedFolderUri(header) === uri);
    }

    async function render() {
      frame = 0;
      const current = ++revision;
      const targets = new Map();
      if (covers.size) {
        const nodes = [...document.querySelectorAll(`${listTitles}, ${gridTitles}`)];
        const candidates = await Promise.all(nodes.map(async node => {
          const isList = node.id.startsWith("listrow-title-");
          const attribute = isList || node.id.startsWith("card-title-") ? "id" : "aria-labelledby";
          const label = node.getAttribute(attribute);
          const prefix = isList ? "listrow-title-" : "card-title-";
          const uri = label.split(/\s/, 1)[0].slice(prefix.length);
          return { node, attribute, label, isList, key: await folderKey(uri) };
        }));
      if (revision !== current) return;
        for (const { node, attribute, label, isList, key } of candidates) {
          if (!node.isConnected || node.getAttribute(attribute) !== label || !key) continue;
          if (!covers.has(key)) continue;
          const row = isList ? node.closest(".main-yourLibraryX-listItem")
            : node.closest('.card, [data-encore-id="card"], [role="group"]');
          const artwork = isList ? row?.querySelector(listArtwork)
            : row?.querySelector(".main-cardImage-imageWrapper")
              ?? row?.querySelector(".r0iYJkplatcKtS3eI9BA");
          if (artwork instanceof HTMLElement) targets.set(artwork, key);
        }
      }
      for (const [artwork, cover] of rendered) {
        if (targets.get(artwork) === cover.key && covers.get(cover.key) === cover.url
            && artwork.contains(cover.image)) continue;
        cover.image.remove();
        artwork.classList.remove("sfe-cover");
        rendered.delete(artwork);
      }
      for (const [artwork, key] of targets) {
        if (rendered.has(artwork)) continue;
        const url = covers.get(key);
        const image = document.createElement("img");
        image.src = url;
        image.alt = "";
        image.className = "sfe-folder-image";
        artwork.append(image);
        artwork.classList.add("sfe-cover");
        rendered.set(artwork, { key, url, image });
      }
      const appearances = await renderBackgrounds();
      if (revision !== current) return;
      const active = new Set();
      for (const { header, gradient } of appearances) {
        const surface = header.closest(".main-yourLibraryX-libraryContainer");
        if (!surface) continue;
        active.add(surface);
        surface.classList.add("sfe-folder-surface");
        surface.style.setProperty("--sfe-folder-gradient", gradient);
      }
      for (const surface of decorated) {
        if (active.has(surface)) continue;
        surface.classList.remove("sfe-folder-surface");
        surface.style.removeProperty("--sfe-folder-gradient");
        decorated.delete(surface);
      }
      for (const surface of active) decorated.add(surface);
    }

    function schedule() {
      if (!frame) frame = requestAnimationFrame(() => void render().catch(console.error));
    }

    async function reload() {
      const entries = await transact(database, "readonly", store => store.getAll());
      for (const url of covers.values()) URL.revokeObjectURL(url);
      records = new Map(entries.map(entry => [entry.key, entry]));
      covers = new Map(entries.filter(entry => entry.image)
        .map(entry => [entry.key, URL.createObjectURL(entry.image)]));
      gradients = new Map();
      revision++;
      schedule();
    }

    const styles = document.createElement("style");
    styles.textContent = `
      .sfe-cover { position: relative; }
      .sfe-cover > .sfe-folder-image { position: absolute; inset: 0; width: 100%; height: 100%;
        object-fit: cover; border-radius: inherit; z-index: 1; pointer-events: none; }
      .sfe-cover :is(.WAc4pJu2EshSMM7cQK9c, .Y3i0QVby7QVDsOh2l0_m,
        [data-testid="play-button"]), .sfe-cover + .Y3i0QVby7QVDsOh2l0_m { z-index: 2; }
      .main-yourLibraryX-libraryContainer.sfe-folder-surface {
        background-image: var(--sfe-folder-gradient); background-repeat: no-repeat; }
      .sfe-dialog { color: #f3f1f7; display: grid; gap: 18px; width: 100%; max-width: 520px;
        min-width: 0; box-sizing: border-box; container-type: inline-size; }
      .sfe-dialog p, .sfe-dialog figure { margin: 0; }
      .sfe-editor { display: grid; grid-template-columns: minmax(0, .8fr) minmax(0, 1fr);
        align-items: start; gap: 22px; }
      .sfe-preview { aspect-ratio: 1; display: grid; place-items: center; overflow: hidden;
        border: 1px solid #ffffff22; border-radius: 16px; background: #262430; }
      .sfe-preview img { width: 75%; aspect-ratio: 1; object-fit: cover; border-radius: 10px;
        box-shadow: 0 8px 24px #0007; }
      .sfe-preview span { font-size: 13px; color: #e9e3f4; }
      .sfe-fields { display: grid; gap: 15px; min-width: 0; }
      .sfe-field { display: grid; gap: 7px; font-size: 13px; font-weight: 600; }
      .sfe-field :is(select, input:not([type=file])) { box-sizing: border-box; width: 100%; min-height: 40px;
        color: inherit; padding: 8px 11px; border-radius: 8px; border: 1px solid #ffffff35;
        background: #272531; font: inherit; }
      .sfe-button { display: inline-grid; place-items: center; min-height: 40px; box-sizing: border-box;
        border: 1px solid #ffffff39; border-radius: 9px; padding: 7px 14px; background: #302c3b;
        color: #f3f1f7; font: 600 13px/1.3 system-ui, sans-serif; cursor: pointer; text-align: center; }
      .sfe-button:hover { background: #41384e; }
      .sfe-button:has(input:focus-visible), .sfe-dialog :is(button, input, select):focus-visible {
        outline: 2px solid #d5bcff; outline-offset: 3px; }
      .sfe-button input[type=file] { position: absolute; width: 1px; height: 1px; clip-path: inset(50%); }
      .sfe-button:has(:disabled), .sfe-button:disabled { opacity: .55; cursor: default; }
      .sfe-primary { border-color: transparent; background: #e2d2ff; color: #22143a; }
      .sfe-primary:not(:disabled):hover { background: #f0e8ff; }
      .sfe-footer { display: flex; align-items: center; justify-content: space-between;
        gap: 14px; border-top: 1px solid #ffffff20; padding-top: 14px; }
      .sfe-footer .sfe-button { flex: 0 0 auto; }
      .sfe-dialog .sfe-muted, .sfe-status { color: #c5bbd0; font-size: 13px; line-height: 1.5; }
      .sfe-import-panel { border: 1px solid #ffffff24; background: #262430; border-radius: 12px;
        padding: 16px; display: grid; gap: 12px; justify-items: start; }
      @container (max-width: 340px) {
        .sfe-editor { grid-template-columns: 1fr; }
        .sfe-preview { width: min(170px, 100%); justify-self: center; }
      }
    `;
    document.head.append(styles);
    new MutationObserver(schedule).observe(document.body, {
      subtree: true, childList: true, attributes: true, characterData: true,
      attributeFilter: ["id", "aria-labelledby", "aria-label"]
    });
    await reload();

    async function editCover(uri) {
      const key = await folderKey(uri);
      if (!key) return;
      const content = document.createElement("div");
      content.className = "sfe-dialog";
      const editor = document.createElement("div");
      editor.className = "sfe-editor";
      const fields = document.createElement("div");
      fields.className = "sfe-fields";
      const picker = document.createElement("input");
      picker.type = "file";
      picker.accept = "image/jpeg,image/png,image/webp";
      picker.setAttribute("aria-label", "Escolher foto da pasta");
      const photoButton = document.createElement("label");
      photoButton.className = "sfe-button";
      photoButton.textContent = "Escolher foto";
      photoButton.append(picker);
      const backgroundLabel = document.createElement("label");
      backgroundLabel.className = "sfe-field";
      backgroundLabel.textContent = "Fundo da pasta";
      const background = document.createElement("select");
      const choices = [
        ["auto", "Automático pela capa"], ["stock", "Padrão do Spotify"],
        ["#845EC2", "Violeta"], ["#3184A0", "Oceano"], ["#268265", "Floresta"],
        ["#C06B48", "Terracota"], ["#AE517B", "Framboesa"], ["hex", "HEX personalizado"]
      ];
      for (const [value, label] of choices) background.add(new Option(label, value));
      backgroundLabel.append(background);
      const hex = document.createElement("input");
      hex.type = "text";
      hex.maxLength = 7;
      hex.placeholder = "#845EC2";
      hex.setAttribute("aria-label", "Cor HEX do fundo");
      let savedBackground = records.get(key)?.background ?? "auto";
      background.value = choices.some(([value]) => value === savedBackground) ? savedBackground : "hex";
      if (background.value === "hex") hex.value = savedBackground;
      hex.hidden = background.value !== "hex";
      const preview = document.createElement("img");
      preview.alt = "Prévia da capa";
      const frame = document.createElement("figure");
      frame.className = "sfe-preview";
      const emptyPreview = document.createElement("span");
      emptyPreview.textContent = "Sem capa personalizada";
      if (covers.has(key)) preview.src = covers.get(key);
      else preview.hidden = true;
      emptyPreview.hidden = !preview.hidden;
      frame.append(preview, emptyPreview);
      const save = document.createElement("button");
      save.type = "button";
      save.className = "sfe-button sfe-primary";
      save.textContent = "Salvar";
      save.disabled = true;
      const status = document.createElement("p");
      status.className = "sfe-status";
      status.setAttribute("role", "status");
      status.textContent = "Capas e fundos ficam salvos neste dispositivo.";
      const footer = document.createElement("div");
      footer.className = "sfe-footer";
      let image;
      let previewUrl;
      function chosenBackground() {
        if (background.value !== "hex") return background.value;
        const value = hex.value.trim().replace(/^#/, "").toUpperCase();
        return /^[A-F0-9]{6}$/.test(value) ? "#" + value : null;
      }
      function updateSave() {
        const choice = chosenBackground();
        save.disabled = !choice || (!image && choice === savedBackground);
        const source = image ?? records.get(key)?.image;
        if (!choice || choice === "stock" || (choice === "auto" && !source)) {
          frame.style.removeProperty("background-image");
        } else if (choice === "auto") {
          void automaticColor(source).then(rgb => {
            if (chosenBackground() === "auto" && (image ?? records.get(key)?.image) === source) showGradient(rgb);
          }).catch(() => {});
        } else {
          showGradient(choice.slice(1).match(/../g).map(value => parseInt(value, 16)));
        }
      }
      function showGradient(rgb) {
        frame.style.backgroundImage = `linear-gradient(rgb(${rgb.map(value => Math.floor(value * .58)).join(" ")}), #211c2a)`;
      }
      background.onchange = () => {
        hex.hidden = background.value !== "hex";
        updateSave();
      };
      hex.oninput = updateSave;
      picker.onchange = async () => {
        const file = picker.files?.[0];
        if (!file) return;
        picker.disabled = save.disabled = true;
        try {
          image = await preparePhoto(file);
          if (previewUrl) URL.revokeObjectURL(previewUrl);
          previewUrl = URL.createObjectURL(image);
          preview.src = previewUrl;
          preview.hidden = false;
          emptyPreview.hidden = true;
          status.textContent = "Confira o recorte antes de salvar.";
        } catch {
          image = undefined;
          status.textContent = "Não foi possível abrir a foto. Escolha um JPG, PNG ou WebP de até 20 MB.";
        } finally {
          picker.disabled = false;
          updateSave();
          picker.value = "";
        }
      };
      save.onclick = async () => {
        const choice = chosenBackground();
        if (!choice || (!image && choice === savedBackground)) return;
        const change = { key, background: choice };
        if (image) change.image = image;
        picker.disabled = save.disabled = true;
        background.disabled = hex.disabled = true;
        try {
          await transact(database, "readwrite", store => mergeRecords(store, new Map([[key, change]])));
          await reload();
          savedBackground = choice;
          image = undefined;
          if (covers.has(key)) preview.src = covers.get(key);
          if (previewUrl) URL.revokeObjectURL(previewUrl);
          previewUrl = undefined;
          status.textContent = "Personalização salva.";
        } catch {
          status.textContent = "Não foi possível salvar a personalização.";
          updateSave();
        } finally {
          picker.disabled = false;
          background.disabled = hex.disabled = false;
        }
      };
      fields.append(photoButton, backgroundLabel, hex);
      editor.append(frame, fields);
      footer.append(status, save);
      content.append(editor, footer);
      updateSave();
      api.PopupModal.display({ title: "Personalizar pasta", content, isLarge: false });
      const observer = new MutationObserver(() => {
        if (content.isConnected) return;
        if (previewUrl) URL.revokeObjectURL(previewUrl);
        observer.disconnect();
      });
      observer.observe(document.body, { childList: true, subtree: true });
    }

    if (api.ContextMenu?.Item) {
      new api.ContextMenu.Item("Personalizar pasta", uris => void editCover(uris[0]).catch(console.error),
        uris => uris.length === 1 && folderUri.test(uris[0]), "playlist-folder").register();
    }

    new api.Menu.Item("Exportar personalização de pastas", false, async () => {
      try {
        const entries = await transact(database, "readonly", store => store.getAll());
        const url = URL.createObjectURL(await writeBackup(entries));
        const link = document.createElement("a");
        link.href = url;
        link.download = "SpotifyFolders.zip";
        document.body.append(link);
        link.click();
        link.remove();
        setTimeout(() => URL.revokeObjectURL(url), 30000);
      } catch {
        api.showNotification?.("Não foi possível exportar o ZIP de pastas.", true);
      }
    }).register();

    new api.Menu.Item("Importar capas de pastas", false, () => {
      const content = document.createElement("div");
      content.className = "sfe-dialog";
      const note = document.createElement("p");
      note.className = "sfe-muted";
      note.textContent = "Escolha um ZIP de backup de pastas. As capas e os fundos são associados pelo ID.";
      const picker = document.createElement("input");
      picker.type = "file";
      picker.accept = ".zip,application/zip";
      picker.setAttribute("aria-label", "Selecionar ZIP de capas");
      const panel = document.createElement("div");
      panel.className = "sfe-import-panel";
      const label = document.createElement("label");
      label.className = "sfe-button sfe-primary";
      label.textContent = "Selecionar ZIP";
      label.append(picker);
      const status = document.createElement("p");
      status.className = "sfe-status";
      status.setAttribute("role", "status");
      picker.onchange = async () => {
        const file = picker.files?.[0];
        if (!file) return;
        picker.disabled = true;
        status.textContent = "Validando o ZIP…";
        try {
          const { covers, backgrounds } = await readBackup(file);
          for (const [key, background] of backgrounds) {
            covers.set(key, { ...covers.get(key), key, background });
          }
          await transact(database, "readwrite", store => mergeRecords(store, covers));
          await reload();
          status.textContent = "Backup importado. Confira sua biblioteca.";
        } catch (error) {
          status.textContent = "Não foi possível importar. Confira se é um ZIP válido de pastas.";
        } finally {
          picker.value = "";
          picker.disabled = false;
        }
      };
      panel.append(label, status);
      content.append(note, panel);
      api.PopupModal.display({ title: "Importar personalização", content, isLarge: false });
    }).register();
  }

  if (typeof module === "object" && module.exports) module.exports = { readBackup, writeBackup, folderKey };
  else void start().catch(console.error);
})();
