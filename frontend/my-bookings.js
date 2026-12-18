function paymentNote(booking) {
  if (["REJECTED", "CANCELLED", "EXPIRED"].includes(booking.status)) return "No payment due";
  if (booking.paidAt) return "Payment received at pickup";
  return booking.payAtPickup ? "Pay at pickup" : "Payment status not recorded";
}

async function cancelRequest(id, button) {
  const reason=prompt("Release this slot? Enter an optional reason (240 characters). OK confirms cancellation.","");
  if(reason===null)return;
  if(reason.length>240)return showToast("Use 240 characters or fewer.","error");
  button.disabled = true;
  try {
    const res = await authFetch(`${BOOKING_API}/${id}/cancel`, { method: "PUT",headers:{"Content-Type":"application/json"},body:JSON.stringify({reason}) });
    if (!res.ok) throw new Error(await errorMessage(res));
    showToast("Request cancelled. No payment is due.", "success");
  } catch (error) {
    showToast(error.message, "error");
  } finally {
    button.disabled = false;
    document.getElementById("bookingLookupResult").hidden = true;
    await loadMyBookings();
  }
}

function statusClass(status) {
  return String(status || "").toLowerCase();
}

let bookingRequest=0, lastBookings='';
const editingBooking=()=>document.querySelector('#myBookingsList details[open], #myBookingsList input:focus, #myBookingsList button:disabled.cancel-request, dialog[open]');
async function loadMyBookings(quiet=false) {
  if (!currentUser || !userToken()) return;

  const list = document.getElementById("myBookingsList");
  const owner=userToken(), request=++bookingRequest;
  if (!quiet) rideDashboard.clear();
  if (!quiet) list.innerHTML =
    `<div class="lookup-loading">Loading your bookings…</div>`;

  try {
    const res = await authFetch(
      `${BOOKING_API}/my`,
      { cache: "no-store" },
    );

    if (!res.ok) {
      throw new Error(await errorMessage(res));
    }

    const bookings = await res.json();
    if(request!==bookingRequest || owner!==userToken()) return;
    const snapshot=JSON.stringify(bookings);
    if(quiet && editingBooking()) return;
    if(quiet && snapshot===lastBookings && !document.getElementById('rideDashboard').hidden){rideDashboard.update();return;}
    lastBookings=snapshot;
    bookings.sort(rideDashboard.sort);
    list.innerHTML = bookings
      .map((booking) => {
        const rentalType = String(
          booking.rentalType || "DAILY",
        ).toUpperCase();

        const isHourly = rentalType === "HOURLY";

        const pickupText =
          isHourly && booking.pickupTime
            ? `${booking.date} • ${formatPickupTime(
                booking.pickupTime,
              )}`
            : booking.date;

        const durationText = isHourly
          ? `${booking.durationHours ?? "—"} hour${
              booking.durationHours === 1 ? "" : "s"
            }`
          : `${booking.durationDays ?? "—"} day${
              booking.durationDays === 1 ? "" : "s"
            }`;

        return `
          <article class="my-booking-card">

            <div class="my-booking-top">
              <span class="booking-number">
                #${booking.id}
              </span>

              <span
                class="status-badge status-${statusClass(
                  booking.status,
                )}"
              >
                ${escapeHtml(booking.status)}
              </span>
            </div>

            <h3>${escapeHtml(booking.bikeName)}</h3>

            <div class="my-booking-meta">
              <span>
                Pickup
                <strong>${escapeHtml(pickupText)}</strong>
              </span>

              <span>
                ${escapeHtml(rentalType)} •
                ${escapeHtml(durationText)}
              </span>

              <span>
                ₹${Number(
                  booking.totalAmount || 0,
                ).toFixed(2)}
              </span>
            </div>

            <p class="payment-note">${paymentNote(booking)}</p>
            ${booking.discountAmount ? `<p class="payment-note">Saved ₹${Number(booking.discountAmount).toFixed(2)} with ${escapeHtml(booking.couponCode)}</p>` : ""}
            ${tripHistory(booking)}${tripOptions(booking,false)}${changeControls(booking)}
            ${rides.actions(booking)}
            ${booking.status === "PENDING" ? `<button type="button" class="cancel-request" onclick="cancelRequest(${Number(booking.id)}, this)">Cancel request</button>` : ""}
            <button
              class="booking-detail-btn"
              type="button"
              onclick="openOwnedBooking(${booking.id})"
            >
              View details
            </button>

          </article>`;
      })
      .join("");
    rideDashboard.show(bookings);
  } catch (error) {
    if(quiet || request!==bookingRequest || owner!==userToken()) return;
    list.innerHTML = `
      <div class="empty-state error-state">
        <strong>Could not load your bookings.</strong>
        <small>${escapeHtml(error.message)}</small>
      </div>`;
  }
}

async function openOwnedBooking(id) {
  document.getElementById("bookingLookupId").value = id;
  document
    .getElementById("booking-status")
    .scrollIntoView({ behavior: "smooth", block: "center" });
  await checkBookingStatus();
}

async function checkBookingStatus(event) {
  if (event) event.preventDefault();

  if (!requireUser("my-bookings.html#booking-status")) return;

  const owner=userToken();
  const input = document.getElementById("bookingLookupId");
  const error = document.getElementById("bookingLookupError");
  const result = document.getElementById("bookingLookupResult");
  const button = document.getElementById("bookingLookupButton");

  const id = Number(input.value);

  input.classList.remove("input-error");
  input.removeAttribute("aria-invalid");
  error.textContent = "";

  if (!Number.isInteger(id) || id <= 0) {
    input.classList.add("input-error");
    input.setAttribute("aria-invalid", "true");
    error.textContent =
      "Enter a valid positive Booking ID.";
    result.hidden = true;
    input.focus();
    return;
  }

  setButtonLoading(
    button,
    true,
    "Checking…",
    "Check Status",
  );

  result.hidden = false;

  result.innerHTML =
    `<div class="lookup-loading">Checking booking #${id}…</div>`;

  try {
    const res = await authFetch(
      `${BOOKING_API}/${id}`,
      { cache: "no-store" },
    );

    if (res.status === 404) {
      throw new Error(
        "Booking not found in your account.",
      );
    }

    if (!res.ok) {
      throw new Error(await errorMessage(res));
    }

    const booking = await res.json();
    if(!currentUser || owner!==userToken())return;

    const rentalType = String(
      booking.rentalType || "DAILY",
    ).toUpperCase();

    const isHourly = rentalType === "HOURLY";

    const pickupText =
      isHourly && booking.pickupTime
        ? `${booking.date} • ${formatPickupTime(
            booking.pickupTime,
          )}`
        : booking.date;

    const durationText = isHourly
      ? `${booking.durationHours ?? "—"} hour${
          booking.durationHours === 1 ? "" : "s"
        }`
      : `${booking.durationDays ?? "—"} day${
          booking.durationDays === 1 ? "" : "s"
        }`;

    result.innerHTML = `
      <div class="lookup-grid">

        <div>
          <span>Booking</span>
          <strong>#${booking.id}</strong>
        </div>

        <div>
          <span>Bike</span>
          <strong>${escapeHtml(booking.bikeName)}</strong>
        </div>

        <div>
          <span>Pickup</span>
          <strong>${escapeHtml(pickupText)}</strong>
        </div>

        <div>
          <span>Rental</span>
          <strong>${escapeHtml(rentalType)}</strong>
        </div>

        <div>
          <span>Duration</span>
          <strong>${escapeHtml(durationText)}${booking.extensionStatus==='APPROVED'?' + '+Number(booking.extensionHours)+' hours':''}</strong>
        </div>
        ${booking.extensionStatus==='APPROVED'?`<div><span>Updated return</span><strong>${shopStamp(booking.endDateTime)}</strong></div>
          <div><span>Agreed extra rent (separate)</span><strong>₹${Number(booking.extensionQuote)}</strong></div>`:''}
        <div>
          <span>Original rental total</span>
          <strong>
            ₹${Number(
              booking.totalAmount || 0,
            ).toFixed(2)}
          </strong>
        </div>

        <div><span>Payment</span><strong>${paymentNote(booking)}</strong></div>
        <div>
          <span>Status</span>
          <strong
            class="status-badge status-${statusClass(
              booking.status,
            )}"
          >
            ${escapeHtml(booking.status)}
          </strong>
        </div>

      </div>`;
  } catch (error) {
    result.innerHTML = `
      <div class="lookup-error">
        <strong>Cannot open booking #${id}.</strong>
        <span>${escapeHtml(error.message)}</span>
      </div>`;
  } finally {
    setButtonLoading(
      button,
      false,
      "Checking…",
      "Check Status",
    );
  }
}

function syncRideStatus(){
  if(document.hidden || !currentUser || editingBooking()) return;
  const box=document.getElementById('myBookingsContent')?.getBoundingClientRect();
  if(box && box.bottom>0 && box.top<innerHeight) loadMyBookings(true);
}
setInterval(syncRideStatus,30000);
document.addEventListener('visibilitychange',syncRideStatus);


function clearBookingPage(){
  bookingRequest++;
  lastBookings='';
  rideDashboard.clear(true);
  document.getElementById('bookingLookupForm').reset();
  const result=document.getElementById('bookingLookupResult');
  result.hidden=true;
  result.replaceChildren();
  document.getElementById('rideDialog').close();
  document.querySelectorAll('dialog.trip-panel').forEach(d=>d.close());
}
function openBookingModal(id){
  location.assign('vehicles.html?book='+Number(id)+'#vehicles');
}
document.getElementById('bookingLookupForm').addEventListener('submit',checkBookingStatus);
document.querySelectorAll('a[href^="account.html"]').forEach(link=>link.addEventListener('click',()=>{
  if(!currentUser)localStorage.setItem('bikeRentalReturnTo','my-bookings.html'+location.hash);
}));
window.addEventListener('pageshow',event=>{if(event.persisted)location.reload()});
restoreUserSession().then(()=>{
  if(!currentUser)return;
  if(location.hash==='#booking-status')document.getElementById('booking-status').scrollIntoView();
  if(localStorage.getItem('ride.saved'))fetch(BIKE_API,{cache:'no-store'}).then(res=>res.json()).then(list=>{
    if(Array.isArray(list)){ bikes=list;rideDashboard.update(); }
  }).catch(()=>showToast('Could not refresh saved vehicles.','info'));
});
