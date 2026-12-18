"use strict";

const statusMessage = document.getElementById("status");
const locationFragment = new URLSearchParams(location.hash.slice(1));
const coordinates = locationFragment.get("coordinates") ?? "";
const [latitude, longitude] = coordinates.split(",").map(Number);
const validCoordinates = /^-?\d{1,3}(?:\.\d+)?,-?\d{1,3}(?:\.\d+)?$/.test(coordinates)
    && Number.isFinite(latitude) && Math.abs(latitude) <= 90
    && Number.isFinite(longitude) && Math.abs(longitude) <= 180;

async function showMap() {
    if (!validCoordinates) {
        statusMessage.textContent = "Abre esta página desde una ficha con ubicación registrada.";
        return;
    }
    const pin = new URL("https://www.google.com/maps/search/");
    pin.search = new URLSearchParams({ api: "1", query: coordinates });
    const link = document.getElementById("exact-pin");
    link.href = pin.toString();
    link.hidden = false;
    if (location.protocol !== "https:") {
        statusMessage.textContent = "La vista integrada requiere la dirección HTTPS autorizada.";
        return;
    }

    try {
        const response = await fetch("google-maps-config.json", { cache: "no-store", credentials: "omit", redirect: "error" });
        if (!response.ok) throw new Error();
        const { apiKey } = await response.json();
        if (typeof apiKey !== "string" || !/^[A-Za-z0-9_-]{20,128}$/.test(apiKey)) throw new Error();

        const map = document.getElementById("map");
        const type = document.getElementById("map-type");
        const recenter = document.getElementById("recenter");
        const showRequestedView = () => {
            const embed = new URL("https://www.google.com/maps/embed/v1/view");
            embed.search = new URLSearchParams({ key: apiKey, center: coordinates, zoom: "15", maptype: type.value });
            map.src = embed.toString();
            map.hidden = false;
            statusMessage.textContent = "Vista centrada solicitada a Google. Para ver el marcador, usa el enlace superior.";
        };
        type.addEventListener("change", showRequestedView);
        recenter.addEventListener("click", showRequestedView);
        document.getElementById("view-controls").hidden = false;
        recenter.hidden = false;
        showRequestedView();
    } catch {
        statusMessage.textContent = "Google Maps Embed no está configurado. Puedes abrir el marcador en Google Maps.";
    }
}

showMap();
