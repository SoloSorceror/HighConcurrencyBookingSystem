import { useCallback, useEffect, useState } from 'react';
import { getCities } from './api/client.js';
import { AdminStudioView } from './components/AdminStudioView.jsx';
import { AuthModal } from './components/AuthModal.jsx';
import { MyBookingsView } from './components/MyBookingsView.jsx';
import { Navbar } from './components/Navbar.jsx';
import { SeatBookingView } from './components/SeatBookingView.jsx';
import { ShowExplorer } from './components/ShowExplorer.jsx';
import { ToastStack } from './components/ToastStack.jsx';

const MAILPIT_URL = 'http://localhost:8026';

export default function App() {
  const [cities, setCities] = useState([]);
  const [selectedCityId, setSelectedCityId] = useState('');
  const [activeTab, setActiveTab] = useState('explore');
  const [selectedShow, setSelectedShow] = useState(null);
  const [resumedBooking, setResumedBooking] = useState(null);
  const [exploreDate, setExploreDate] = useState('');
  const [authModalOpen, setAuthModalOpen] = useState(false);
  const [toasts, setToasts] = useState([]);

  const dismissToast = useCallback((id) => {
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

  const notify = useCallback(
    (type, message, code = null) => {
      const id = `${Date.now()}-${Math.random().toString(36).slice(2, 6)}`;
      setToasts((prev) => [...prev.slice(-3), { id, type, message, code }]);
      setTimeout(() => dismissToast(id), 5200);
    },
    [dismissToast]
  );

  const loadCities = useCallback(
    async (preferCityId = null) => {
      try {
        const list = await getCities();
        setCities(list || []);
        if (preferCityId) {
          setSelectedCityId(preferCityId);
        } else if (list?.length > 0) {
          setSelectedCityId((prev) => prev || String(list[0].id));
        }
      } catch (err) {
        notify('error', err.message, err.errorCode);
      }
    },
    [notify]
  );

  useEffect(() => {
    loadCities();
  }, [loadCities]);

  const currentCity = cities.find((c) => String(c.id) === String(selectedCityId));

  function handleTabChange(tab) {
    setActiveTab(tab);
    if (tab !== 'explore') {
      setSelectedShow(null);
      setResumedBooking(null);
    }
  }

  return (
    <div className="app-shell">
      <Navbar
        cities={cities}
        selectedCityId={selectedCityId}
        onSelectCity={(id) => {
          setSelectedCityId(id);
          setSelectedShow(null);
          setResumedBooking(null);
        }}
        activeTab={activeTab}
        onChangeTab={handleTabChange}
        onOpenAuth={() => setAuthModalOpen(true)}
        mailpitUrl={MAILPIT_URL}
      />

      <main className="page-wrap">
        {activeTab === 'explore' && !selectedShow && !resumedBooking && (
          <ShowExplorer
            cityId={selectedCityId}
            cityName={currentCity?.name}
            initialDate={exploreDate}
            onSelectShow={(show) => {
              setResumedBooking(null);
              setSelectedShow(show);
            }}
            onNotify={notify}
          />
        )}

        {activeTab === 'explore' && (selectedShow || resumedBooking) && (
          <SeatBookingView
            show={selectedShow}
            initialBooking={resumedBooking}
            onBack={() => {
              setSelectedShow(null);
              setResumedBooking(null);
            }}
            onOpenAuth={() => setAuthModalOpen(true)}
            onOpenTickets={() => {
              setSelectedShow(null);
              setResumedBooking(null);
              setActiveTab('tickets');
            }}
            onNotify={notify}
            mailpitUrl={MAILPIT_URL}
          />
        )}

        {activeTab === 'tickets' && (
          <MyBookingsView
            onOpenAuth={() => setAuthModalOpen(true)}
            onResumeBooking={(booking) => {
              setSelectedShow(null);
              setResumedBooking(booking);
              setActiveTab('explore');
            }}
            onNotify={notify}
          />
        )}

        {activeTab === 'admin' && (
          <AdminStudioView
            cities={cities}
            selectedCityId={selectedCityId}
            onCitiesChanged={(newId) => loadCities(newId)}
            onJumpToExplore={(cityId, dateIso) => {
              if (cityId) setSelectedCityId(String(cityId));
              if (dateIso) setExploreDate(dateIso);
              setSelectedShow(null);
              setResumedBooking(null);
              setActiveTab('explore');
            }}
            onNotify={notify}
          />
        )}
      </main>

      <AuthModal
        isOpen={authModalOpen}
        onClose={() => setAuthModalOpen(false)}
        onNotify={notify}
      />

      <ToastStack toasts={toasts} onDismiss={dismissToast} />
    </div>
  );
}
