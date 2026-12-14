// A single-sheet XLSX with inline strings. Vehicle names never become formulas.
function revenueBook(rows) {
  const ns='http://schemas.openxmlformats.org/';
  const rel=ns+'officeDocument/2006/relationships';
  const relationships=(type,target)=>`<Relationships xmlns="${ns}package/2006/relationships"><Relationship Id="rId1" Type="${rel}/${type}" Target="${target}"/></Relationships>`;
  const mime='application/vnd.openxmlformats-officedocument.spreadsheetml.';
  const xml=value=>String(value??'').replace(/[\x00-\x08\x0b\x0c\x0e-\x1f]/g,'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;');
  const data=[['Booking ID','Pickup date','Vehicle','Coupon','Discount INR','Paid INR','Payment recorded'],
    ...rows.map(b=>[String(b.id),b.date,b.bikeName,b.couponCode,Number(b.discountAmount||0),Number(b.totalAmount),b.paidAt]),
    ['Total','','','',...['discountAmount','totalAmount'].map(key=>Number(rows.reduce((sum,b)=>sum+Number(b[key]||0),0).toFixed(2)))]];
  const sheet=data.map((row,i)=>'<row r="'+(i+1)+'">'+row.map((v,j)=>{
    const ref=String.fromCharCode(65+j)+(i+1);
    return typeof v==='number'?`<c r="${ref}"><v>${v}</v></c>`:`<c r="${ref}" t="inlineStr"><is><t>${xml(v)}</t></is></c>`;
  }).join('')+'</row>').join('');
  const files={
    '[Content_Types].xml':`<Types xmlns="${ns}package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="${mime}sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="${mime}worksheet+xml"/></Types>`,
    '_rels/.rels':relationships('officeDocument','xl/workbook.xml'),
    'xl/workbook.xml':`<workbook xmlns="${ns}spreadsheetml/2006/main" xmlns:r="${rel}"><sheets><sheet name="Payments" sheetId="1" r:id="rId1"/></sheets></workbook>`,
    'xl/_rels/workbook.xml.rels':relationships('worksheet','worksheets/sheet1.xml'),
    'xl/worksheets/sheet1.xml':`<worksheet xmlns="${ns}spreadsheetml/2006/main"><cols><col min="1" max="7" width="22" customWidth="1"/><col min="8" max="8" width="12" customWidth="1"/></cols><sheetData>${sheet}</sheetData></worksheet>`
  };
  // ZIP store method, little-endian headers and CRC32.
  const encoder=new TextEncoder(),parts=[],directory=[];
  const u16=n=>[n&255,(n>>>8)&255],u32=n=>[...u16(n),...u16(n>>>16)];
  let offset=0;
  for(const [path,content] of Object.entries(files)){
    const name=encoder.encode(path),bytes=encoder.encode(content);
    let crc=-1;
    for(const b of bytes){crc^=b;for(let i=0;i<8;i++)crc=(crc>>>1)^((crc&1)?0xedb88320:0)}
    const common=[...u16(20),...u16(0),...u16(0),...u16(0),...u16(33),...u32(~crc),...u32(bytes.length),...u32(bytes.length),...u16(name.length),...u16(0)];
    const header=new Uint8Array([...u32(0x04034b50),...common,...name]);
    parts.push(header,bytes);
    directory.push(new Uint8Array([...u32(0x02014b50),...u16(20),...common,...u16(0),...u16(0),...u16(0),...u32(0),...u32(offset),...name]));
    offset+=header.length+bytes.length;
  }
  const end=new Uint8Array([...u32(0x06054b50),...u32(0),...u16(directory.length),...u16(directory.length),
    ...u32(directory.reduce((n,v)=>n+v.length,0)),...u32(offset),...u16(0)]);
  return new Blob([...parts,...directory,end],{type:mime+'sheet'});
}

function exportRevenue(){
  const paid=pickupRows().filter(b=>b.paidAt && ['APPROVED','COMPLETED'].includes(b.status));
  if(!paid.length)return showToast('No recorded payments for these pickup dates.','error');
  const link=document.createElement('a');
  link.href=URL.createObjectURL(revenueBook(paid));
  link.download='BikeRental-payments-'+document.getElementById('insightPeriod').value+'.xlsx';
  document.body.append(link);link.click();link.remove();
  setTimeout(()=>URL.revokeObjectURL(link.href),30000);
}
