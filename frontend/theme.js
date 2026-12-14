(()=>{
  const root=document.documentElement;
  try{if(localStorage.getItem('ride.theme')==='light')root.dataset.theme='light'}catch{}
  document.addEventListener('DOMContentLoaded',()=>{
    const toggle=document.createElement('button');
    toggle.type='button';toggle.className='ride-btn ride-theme';
    const menu=document.querySelector('.navbar .mobile-menu-button');
    if(menu)menu.before(toggle);
    else document.querySelector('.account-card .brand')?.after(toggle);
    function render(){
      const light=root.dataset.theme==='light';
      toggle.textContent=light?'☾':'☀';
      toggle.title='Switch to '+(light?'dark':'light')+' mode';
      toggle.setAttribute('aria-label',toggle.title);
      document.querySelector('meta[name="theme-color"]')?.setAttribute('content',light?'#f5f7fb':'#0a0f1e');
    }
    toggle.onclick=()=>{
      root.dataset.theme=root.dataset.theme==='light'?'dark':'light';
      try{localStorage.setItem('ride.theme',root.dataset.theme)}catch{}
      render();
    };
    render();
  });
})();
