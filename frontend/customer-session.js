const onBookingsPage=!!document.getElementById("myBookingsList");
const API_BASE = window.BIKE_RENTAL_CONFIG.API_BASE_URL.replace(/\/$/, "");
const BIKE_API = `${API_BASE}/api/bikes`;
const BOOKING_API = `${API_BASE}/api/bookings`;
const USER_API = `${API_BASE}/api/users`;
const USER_TOKEN_KEY = "bikeRentalUserToken";
const USER_PROFILE_KEY = "bikeRentalUserProfile";

let bikes = [];
let selectedBike = null;
let currentUser = null;
let lastFocusedElement = null;
let bikeAvailability = null;
let dailyAvailability = null;
let selectedTimePeriod = "AM";
let availabilityRequestSequence = 0;
let dailyAvailabilityRequestSequence = 0;

const MAX_PICKUP_DAYS = 90;

function escapeHtml(value = "") {
  return String(value)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#039;");
}

function cardImage(url) {
  // Only transform standard, versioned Cloudinary public uploads.
  return url.replace(/^(https:\/\/res\.cloudinary\.com\/[\w-]+\/image\/upload\/)(?=v\d+\/)/,
    "$1f_auto,q_auto,c_limit,w_840/");
}

function imageSrc(imageUrl) {
  if (!imageUrl) return "";
  if (/^https?:\/\//i.test(imageUrl)) return imageUrl;
  return `${API_BASE}/${imageUrl.replace(/^\//, "")}`;
}

function localToday() {
  return new Intl.DateTimeFormat("sv-SE",{timeZone:"Asia/Kolkata"}).format(new Date());
}

function userToken() {
  return localStorage.getItem(USER_TOKEN_KEY) || "";
}

function saveUserSession(auth) {
  localStorage.setItem(USER_TOKEN_KEY, auth.token);
  if (auth.user)
    localStorage.setItem(USER_PROFILE_KEY, JSON.stringify(auth.user));
}

function clearUserSession() {
  localStorage.removeItem(USER_TOKEN_KEY);
  localStorage.removeItem(USER_PROFILE_KEY);
  currentUser = null;
  if(onBookingsPage)clearBookingPage();
}

async function authFetch(url, options = {}) {
  const token = userToken();
  const headers = new Headers(options.headers || {});
  if (token) headers.set("Authorization", `Bearer ${token}`);
  const response = await fetch(url, { ...options, headers });
  if (response.status === 401 && token) {
    clearUserSession();
    updateAccountUi();
  }
  return response;
}

async function errorMessage(res) {
  try {
    const data = await res.json();
    return data.message || data.error || `Request failed (${res.status})`;
  } catch {
    try {
      const text = await res.text();
      return text || `Request failed (${res.status})`;
    } catch {
      return `Request failed (${res.status})`;
    }
  }
}

function showToast(message, type = "success") {
  const container = document.getElementById("toastContainer");
  const toast = document.createElement("div");
  toast.className = `toast ${type}`;
  toast.textContent = message;
  container.appendChild(toast);
  requestAnimationFrame(() => toast.classList.add("show"));
  setTimeout(() => {
    toast.classList.remove("show");
    setTimeout(() => toast.remove(), 250);
  }, 3200);
}

function setButtonLoading(button, loading, loadingText, normalText) {
  button.disabled = loading;
  button.textContent = loading ? loadingText : normalText;
  button.classList.toggle("is-loading", loading);
}

function updateAccountUi() {
  const accountLink = document.getElementById("accountLink");
  const myBookingsLink = document.getElementById("myBookingsLink");
  const userMenu = document.getElementById("userMenu");
  const userAvatar = document.getElementById("userAvatar");
  const userMenuName = document.getElementById("userMenuName");

  const authNotice = document.getElementById("myBookingsAuthNotice");
  const bookingsContent = document.getElementById("myBookingsContent");

  const mobileUserSummary = document.getElementById("mobileUserSummary");
  const mobileUserAvatar = document.getElementById("mobileUserAvatar");
  const mobileUserName = document.getElementById("mobileUserName");
  const mobileAccountLink = document.getElementById("mobileAccountLink");
  const mobileProfileLink = document.getElementById("mobileProfileLink");
  const mobileLogoutButton = document.getElementById("mobileLogoutButton");

  if(onBookingsPage)document.getElementById("booking-status").hidden=!currentUser;
  if (currentUser) {
    accountLink.hidden = true;
    myBookingsLink.hidden = false;
    userMenu.hidden = false;

    const fullName = currentUser.fullName?.trim() || "User";
    const names = fullName.split(/\s+/);
    const firstName = names[0] || "User";

    const initials =
      names.length > 1
        ? `${names[0][0]}${names[names.length - 1][0]}`
        : firstName[0];

    userMenuName.textContent = firstName;
    userAvatar.textContent = initials.toUpperCase();

    if (mobileUserSummary) mobileUserSummary.hidden = false;
    if (mobileUserName) mobileUserName.textContent = firstName;
    if (mobileUserAvatar) mobileUserAvatar.textContent = initials.toUpperCase();
    if (mobileAccountLink) mobileAccountLink.hidden = true;
    if (mobileProfileLink) mobileProfileLink.hidden = false;
    if (mobileLogoutButton) mobileLogoutButton.hidden = false;

    if(authNotice) authNotice.hidden = true;
    if(bookingsContent) bookingsContent.hidden = false;
  } else {
    accountLink.hidden = false;
    accountLink.textContent = "Login / Sign Up";

    myBookingsLink.hidden = false;
    userMenu.hidden = true;

    if (mobileUserSummary) mobileUserSummary.hidden = true;
    if (mobileAccountLink) mobileAccountLink.hidden = false;
    if (mobileProfileLink) mobileProfileLink.hidden = true;
    if (mobileLogoutButton) mobileLogoutButton.hidden = true;

    closeUserMenu();

    if(authNotice) authNotice.hidden = false;
    if(bookingsContent) bookingsContent.hidden = true;
  }
}

function toggleUserMenu(event) {
  event.stopPropagation();

  const dropdown = document.getElementById("userMenuDropdown");
  const button = document.getElementById("userMenuButton");

  const willOpen = dropdown.hidden;

  dropdown.hidden = !willOpen;
  button.setAttribute("aria-expanded", String(willOpen));
}

function closeUserMenu() {
  const dropdown = document.getElementById("userMenuDropdown");
  const button = document.getElementById("userMenuButton");

  if (dropdown) {
    dropdown.hidden = true;
  }

  if (button) {
    button.setAttribute("aria-expanded", "false");
  }
}

function openMobileMenu() {
  const drawer = document.getElementById("mobileMenu");
  const overlay = document.getElementById("mobileMenuOverlay");
  const button = document.getElementById("mobileMenuButton");

  if (!drawer || !overlay || !button) return;

  drawer.classList.add("open");
  overlay.classList.add("open");
  drawer.setAttribute("aria-hidden", "false");
  button.setAttribute("aria-expanded", "true");
  document.body.classList.add("mobile-menu-open");
}

function closeMobileMenu() {
  const drawer = document.getElementById("mobileMenu");
  const overlay = document.getElementById("mobileMenuOverlay");
  const button = document.getElementById("mobileMenuButton");

  if (!drawer || !overlay || !button) return;

  drawer.classList.remove("open");
  overlay.classList.remove("open");
  drawer.setAttribute("aria-hidden", "true");
  button.setAttribute("aria-expanded", "false");
  document.body.classList.remove("mobile-menu-open");
}

function toggleMobileMenu(event) {
  event?.stopPropagation();
  const drawer = document.getElementById("mobileMenu");
  if (!drawer) return;

  if (drawer.classList.contains("open")) {
    closeMobileMenu();
  } else {
    openMobileMenu();
  }
}

document.addEventListener("click", closeUserMenu);

document.addEventListener("keydown", (event) => {
  if (event.key === "Escape") {
    closeUserMenu();
    closeMobileMenu();
    if(!onBookingsPage)closeMobileFleetSheets();
  }
});

async function restoreUserSession() {
  const token = userToken();
  if (!token) {
    updateAccountUi();
    return;
  }

  try {
    const res = await authFetch(`${USER_API}/me`, { cache: "no-store" });
    if (!res.ok) throw new Error(await errorMessage(res));
    currentUser = await res.json();
    localStorage.setItem(USER_PROFILE_KEY, JSON.stringify(currentUser));
    updateAccountUi();
    if(onBookingsPage)await loadMyBookings();
  } catch (error) {
    console.warn("User session could not be restored:", error.message);
    clearUserSession();
    updateAccountUi();
  }
}

function requireUser(returnTarget = "vehicles.html#vehicles") {
  if (currentUser && userToken()) return true;
  localStorage.setItem("bikeRentalReturnTo", returnTarget);
  window.location.href = "account.html?mode=login";
  return false;
}

function logoutUser() {
  clearUserSession();
  updateAccountUi();

  showToast("You have been logged out.", "info");
}

function formatPickupTime(time) {
  if (!time || !/^\d{2}:\d{2}$/.test(time)) {
    return "";
  }

  const [hours, minutes] = time.split(":").map(Number);
  const suffix = hours >= 12 ? "PM" : "AM";
  const displayHour = hours % 12 || 12;

  return `${displayHour}:${String(minutes).padStart(2, "0")} ${suffix}`;
}
