// Embed a locally rendered page so the rupee symbol and Unicode names survive export.
function bookingPdf(b) {
  const page=document.createElement('canvas');
  page.width=1190; page.height=1684;
  const ctx=page.getContext('2d');
  const navy='#101b30', orange='#c14900';
  const box=(color,y,h)=>{ctx.fillStyle=color;ctx.fillRect(0,y,page.width,h)};
  const line=(text,x,y,size,color=navy,weight=400,width=1000)=>{
    ctx.fillStyle=color;ctx.font=weight+' '+size+'px sans-serif';
    ctx.fillText(String(text),x,y,width);
  };
  box('#ffffff',0,1684);box(navy,0,275);box('#ff7424',275,10);
  line('BikeRental',90,105,58,'white',700);
  line(b.paidAt?'PAYMENT RECEIPT':'BOOKING SUMMARY',90,202,34,'#ffae70',700);
  line('Booking #'+b.id,90,395,42,orange,700);
  line(b.bikeName,90,484,57,navy,700);
  const hourly=b.rentalType==='HOURLY';
  const fields=[['Status',b.status],['Pickup (IST)',[b.date,b.pickupTime].filter(Boolean).join('  ')],
    ['Duration',hourly?b.durationHours+' hr':b.durationDays+' day(s)'],['Payment',paymentNote(b)]];
  if(b.paidAt)fields.push(['Recorded at',String(b.paidAt).replace('T',' ').split('.')[0]]);
  fields.forEach(([k,v],i)=>{
    const y=610+i*110;
    box('#e2e8f0',y+38,2);
    line(k,90,y,31,'#495970');line(v,435,y,33,navy,600,655);
  });
  box('#fff2e7',1180,165);
  line(b.paidAt?'Amount paid':'Rental total',90,1280,38,navy,600);
  line('INR '+Number(b.totalAmount).toLocaleString('en-IN',{minimumFractionDigits:2,maximumFractionDigits:2}),660,1280,48,orange,700,440);
  line(b.paidAt?'Payment recorded by the shop.':'This summary is not proof of payment.',90,1460,30);
  line('Check My Bookings for the latest status before pickup.',90,1530,28,'#495970');
  const jpg=atob(page.toDataURL('image/jpeg',0.94).split(',')[1]);
  let pdf='%PDF-1.4\n';
  const offsets=[];
  function object(data){offsets.push(pdf.length);pdf+=offsets.length+' 0 obj\n'+data+'\nendobj\n'}
  object('<< /Type /Catalog /Pages 2 0 R >>');
  object('<< /Type /Pages /Kids [3 0 R] /Count 1 >>');
  object('<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /XObject << /Im 4 0 R >> >> /Contents 5 0 R >>');
  object('<< /Type /XObject /Subtype /Image /Width 1190 /Height 1684 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length '+jpg.length+' >>\nstream\n'+jpg+'\nendstream');
  const stream='q 595 0 0 842 0 0 cm /Im Do Q';
  object('<< /Length '+stream.length+' >>\nstream\n'+stream+'\nendstream');
  const xref=pdf.length;
  pdf+='xref\n0 6\n0000000000 65535 f \n'+offsets.map(n=>String(n).padStart(10,'0')+' 00000 n \n').join('')+
       'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n'+xref+'\n%%EOF';
  return new Blob([Uint8Array.from(pdf,c=>c.charCodeAt(0))],{type:'application/pdf'});
}
async function downloadBooking(id,btn){
  btn.disabled=true;
  try{
    const response=await authFetch(BOOKING_API+'/'+id,{cache:'no-store'});
    if(!response.ok)throw Error(await errorMessage(response));
    const b=await response.json();
    const a=document.createElement('a');
    a.href=URL.createObjectURL(bookingPdf(b));
    a.download='BikeRental-'+(b.paidAt?'receipt':'booking')+'-'+id+'.pdf';
    document.body.append(a);a.click();a.remove();
    setTimeout(()=>URL.revokeObjectURL(a.href),30000);
  }catch(err){showToast(err.message,'error')}
  finally{btn.disabled=false}
}
