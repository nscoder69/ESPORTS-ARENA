import { useState, useEffect, useRef, useMemo, useCallback } from 'react';
import { motion } from 'framer-motion';
import { Trophy, Users, ShieldAlert, Loader, Search, RefreshCw, X, Calendar, UserX, AlertCircle, Trash2, CheckCircle, IndianRupee, Clock, Wallet, User as UserIcon, QrCode, Edit3, MessageSquare, Shield, Plus, Key, Copy, Bell, Volume2 } from 'lucide-react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { getAllTournaments, getRegistrationsForTournament, cancelTournament, rescheduleTournament, removeTeamFromTournament, updateTournamentResults, deleteTournament, getUserRegisteredTournaments, updateRoomCredentials } from '../services/tournamentService';
import { getTeamMembers } from '../services/teamService';
import { getAllUsers, blockUser, unblockUser, deleteUser } from '../services/authService';
import { getAdminSupportTickets, replyToSupportTicket } from '../services/supportService';
import { getUserTransactionHistory, getUserWalletBalance, getPendingDeposits, verifyPendingDeposit, getPendingWithdrawals, verifyPendingWithdrawal, getPublicPaymentSettings, updatePaymentSettings, getAllAdmins, updateUserRoleAndPermissions, confirmSuperAdminPromotion } from '../services/walletService';
import { sendAppNotification, playNotificationSound, requestNotificationPermission } from '../services/notificationSoundService';
import logo from '../assets/obitoloo.png';
import qrImageDefault from '../assets/QR.jpeg';
import API, { getImageUrl } from '../services/api';
import LoadingSpinner from '../components/LoadingSpinner';
import AdminArenasTab from '../components/admin/AdminArenasTab';
import Pagination from '../components/Pagination';
import { paginateItems } from '../utils/pagination';

type AdminTab = 'tournaments' | 'arenas' | 'users' | 'support' | 'deposits' | 'withdrawals' | 'game-verifications' | 'payment-settings' | 'access-control';
const VALID_ADMIN_TABS: readonly AdminTab[] = ['tournaments', 'arenas', 'users', 'support', 'deposits', 'withdrawals', 'game-verifications', 'payment-settings', 'access-control'];

const AdminDashboard = () => {
  const navigate = useNavigate();
  const [loading, setLoading] = useState(true);
  const [tournaments, setTournaments] = useState<any[]>([]);
  const [selectedTournament, setSelectedTournament] = useState<any | null>(null);

  const [loadingRegistrations, setLoadingRegistrations] = useState(false);
  const [registrations, setRegistrations] = useState<any[]>([]);

  // Modals state
  const [rescheduleModalOpen, setRescheduleModalOpen] = useState(false);
  const [newMatchTiming, setNewMatchTiming] = useState('');

  const [membersModalOpen, setMembersModalOpen] = useState(false);
  const [selectedTeam, setSelectedTeam] = useState<any>(null);
  const [teamMembers, setTeamMembers] = useState<any[]>([]);
  const [loadingMembers, setLoadingMembers] = useState(false);

  // Results State
  const [resultsModalOpen, setResultsModalOpen] = useState(false);
  const [firstPlaceTeamId, setFirstPlaceTeamId] = useState('');
  const [secondPlaceTeamId, setSecondPlaceTeamId] = useState('');
  const [thirdPlaceTeamId, setThirdPlaceTeamId] = useState('');
  const [teamKills, setTeamKills] = useState<{ [key: string]: number }>({});

  // Room Credentials Modal State
  const [roomModalOpen, setRoomModalOpen] = useState(false);
  const [inputRoomId, setInputRoomId] = useState('');
  const [inputRoomPassword, setInputRoomPassword] = useState('');
  const [savingRoomCredentials, setSavingRoomCredentials] = useState(false);

  // Copy Status States
  const [copiedTxId, setCopiedTxId] = useState<string | null>(null);
  const [copiedUid, setCopiedUid] = useState<string | null>(null);

  const openRoomCredentialsModal = () => {
    if (!selectedTournament) return;
    setInputRoomId(selectedTournament.roomId || '');
    setInputRoomPassword(selectedTournament.roomPassword || '');
    setRoomModalOpen(true);
  };

  const handleSaveRoomCredentials = async (e: React.SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!selectedTournament) return;
    setSavingRoomCredentials(true);
    try {
      const updated = await updateRoomCredentials(selectedTournament.id, inputRoomId, inputRoomPassword);
      setSelectedTournament(updated);
      setRoomModalOpen(false);
      alert("Room ID and Password updated successfully and sent to registered players!");
      fetchTournaments();
    } catch (err: any) {
      alert(err.response?.data?.message || "Failed to update Room credentials");
    } finally {
      setSavingRoomCredentials(false);
    }
  };

  // Action status state
  const [actionLoading, setActionLoading] = useState(false);
  const [actionError, setActionError] = useState('');

  const [tab, setTab] = useState<'active' | 'history'>('active');

  const [currentUser, setCurrentUser] = useState<any>(() => {
    try {
      const userStr = localStorage.getItem('user');
      return userStr ? JSON.parse(userStr) : null;
    } catch {
      return null;
    }
  });

  const isSuperAdmin = currentUser?.role === 'ROLE_SUPER_ADMIN';

  useEffect(() => {
    API.get('/users/me')
      .then(res => {
        if (res.data) {
          localStorage.setItem('user', JSON.stringify(res.data));
          setCurrentUser(res.data);
        }
      })
      .catch(() => {});
  }, []);

  const hasPermission = useCallback((permKey: string): boolean => {
    if (isSuperAdmin) return true;
    if (currentUser?.role !== 'ROLE_ADMIN') return false;
    if (!currentUser?.permissions || !String(currentUser.permissions).trim()) {
      return false;
    }
    return String(currentUser.permissions)
      .split(',')
      .map((p) => p.trim())
      .includes(permKey);
  }, [isSuperAdmin, currentUser?.role, currentUser?.permissions]);

  const getInitialAdminView = (): AdminTab => {
    if (isSuperAdmin || hasPermission('MANAGE_TOURNAMENTS')) return 'tournaments';
    if (hasPermission('MANAGE_ARENAS')) return 'arenas';
    if (hasPermission('MANAGE_USERS')) return 'users';
    if (hasPermission('MANAGE_SUPPORT')) return 'support';
    if (hasPermission('MANAGE_DEPOSITS')) return 'deposits';
    if (hasPermission('MANAGE_WITHDRAWALS')) return 'withdrawals';
    return 'tournaments';
  };

  const [searchParams, setSearchParams] = useSearchParams();
  const currentTabFromUrl = searchParams.get('tab') as AdminTab | null;

  const [adminView, setAdminViewState] = useState<AdminTab>(() => {
    if (currentTabFromUrl && VALID_ADMIN_TABS.includes(currentTabFromUrl)) {
      return currentTabFromUrl;
    }
    return getInitialAdminView();
  });

  // Sync tab state when URL search params change (e.g., system back / forward navigation)
  useEffect(() => {
    if (currentTabFromUrl && VALID_ADMIN_TABS.includes(currentTabFromUrl)) {
      setAdminViewState(prev => (prev === currentTabFromUrl ? prev : currentTabFromUrl));
    }
  }, [currentTabFromUrl]);

  const setAdminView = (view: AdminTab) => {
    setAdminViewState(view);
    setSearchParams({ tab: view });
  };
  const [pendingDeposits, setPendingDeposits] = useState<any[]>([]);
  const [depositsLoading, setDepositsLoading] = useState(false);
  const [depositsError, setDepositsError] = useState('');
  const [pendingWithdrawals, setPendingWithdrawals] = useState<any[]>([]);
  const [withdrawalsLoading, setWithdrawalsLoading] = useState(false);
  const [withdrawalsError, setWithdrawalsError] = useState('');
  const [gameVerifications, setGameVerifications] = useState<any[]>([]);
  const [gameVerificationsLoading, setGameVerificationsLoading] = useState(false);
  const [gameVerificationsError, setGameVerificationsError] = useState('');
  const [rejectModalOpen, setRejectModalOpen] = useState(false);
  const [selectedReqForReject, setSelectedReqForReject] = useState<any | null>(null);
  const [rejectionReasonInput, setRejectionReasonInput] = useState('');
  const [usersList, setUsersList] = useState<any[]>([]);
  const [usersLoading, setUsersLoading] = useState(false);
  const [usersError, setUsersError] = useState('');
  const [userSearchQuery, setUserSearchQuery] = useState('');
  const [regSearchQuery, setRegSearchQuery] = useState('');
  const [adminTournListPage, setAdminTournListPage] = useState(1);
  const [adminRegPage, setAdminRegPage] = useState(1);
  const [usersPage, setUsersPage] = useState(1);
  const [supportPage, setSupportPage] = useState(1);
  const [depositsPage, setDepositsPage] = useState(1);
  const [withdrawalsPage, setWithdrawalsPage] = useState(1);
  const [gameVerifPage, setGameVerifPage] = useState(1);
  const [isPromoteUserModalOpen, setIsPromoteUserModalOpen] = useState(false);
  const [promoteSearchQuery, setPromoteSearchQuery] = useState('');

  // Super Admin Security Confirmation modal state
  const [isSuperAdminConfirmModalOpen, setIsSuperAdminConfirmModalOpen] = useState(false);
  const [superAdminConfirmUser, setSuperAdminConfirmUser] = useState<any>(null);
  const [superAdminConfirmMsg, setSuperAdminConfirmMsg] = useState('');
  const [inputConfirmationCode, setInputConfirmationCode] = useState('');
  const [confirmingSuperAdmin, setConfirmingSuperAdmin] = useState(false);
  const [confirmError, setConfirmError] = useState('');

  // Efficient & accurate computation of user activity stats
  const userStats = useMemo(() => {
    const total = usersList.length;
    const now = Date.now();
    let online = 0;
    for (let i = 0; i < total; i++) {
      const u = usersList[i];
      if (u.lastActiveAt) {
        const diff = now - new Date(u.lastActiveAt).getTime();
        if (diff < 5 * 60 * 1000) {
          online++;
        }
      }
    }
    return {
      total,
      online,
      offline: Math.max(0, total - online),
    };
  }, [usersList]);
  const [notificationPermission, setNotificationPermission] = useState<string>(() => {
    return typeof window !== 'undefined' && 'Notification' in window ? Notification.permission : 'denied';
  });

  const compressImageFile = (file: File, maxWidth = 600, quality = 0.85): Promise<File> => {
    return new Promise((resolve) => {
      const reader = new FileReader();
      reader.onload = (event) => {
        const img = new Image();
        img.onload = () => {
          const canvas = document.createElement('canvas');
          let width = img.width;
          let height = img.height;

          if (width > maxWidth || height > maxWidth) {
            if (width > height) {
              height = Math.round((height * maxWidth) / width);
              width = maxWidth;
            } else {
              width = Math.round((width * maxWidth) / height);
              height = maxWidth;
            }
          }

          canvas.width = width;
          canvas.height = height;

          const ctx = canvas.getContext('2d');
          if (ctx) {
            ctx.drawImage(img, 0, 0, width, height);
            canvas.toBlob(
              (blob) => {
                if (blob) {
                  const compressedFile = new File([blob], file.name.replace(/\.[^/.]+$/, '.jpg'), {
                    type: 'image/jpeg',
                    lastModified: Date.now(),
                  });
                  resolve(compressedFile);
                } else {
                  resolve(file);
                }
              },
              'image/jpeg',
              quality
            );
          } else {
            resolve(file);
          }
        };
        img.onerror = () => resolve(file);
        img.src = event.target?.result as string;
      };
      reader.onerror = () => resolve(file);
      reader.readAsDataURL(file);
    });
  };

  const [supportTickets, setSupportTickets] = useState<any[]>([]);
  const [supportLoading, setSupportLoading] = useState(false);
  const [supportError, setSupportError] = useState('');
  const [supportFilter, setSupportFilter] = useState<'all' | 'pending' | 'resolved'>('all');
  const [replyText, setReplyText] = useState('');
  const [selectedTicket, setSelectedTicket] = useState<any | null>(null);
  const [isReplyModalOpen, setIsReplyModalOpen] = useState(false);

  // User Profile Details Modal state
  const [profileModalOpen, setProfileModalOpen] = useState(false);
  const [selectedProfileUser, setSelectedProfileUser] = useState<any | null>(null);
  const [profileWallet, setProfileWallet] = useState<any | null>(null);
  const [profileTransactions, setProfileTransactions] = useState<any[]>([]);
  const [profileTournaments, setProfileTournaments] = useState<any[]>([]);
  const [loadingProfileDetails, setLoadingProfileDetails] = useState(false);
  const [profileActiveTab, setProfileActiveTab] = useState<'transactions' | 'tournaments'>('transactions');

  // Handle system back navigation for all admin dashboard modals
  const adminModalPushedRef = useRef(false);
  useEffect(() => {
    const isAnyModalOpen =
      rescheduleModalOpen ||
      membersModalOpen ||
      resultsModalOpen ||
      roomModalOpen ||
      rejectModalOpen ||
      isPromoteUserModalOpen ||
      isSuperAdminConfirmModalOpen ||
      isReplyModalOpen ||
      profileModalOpen;

    if (isAnyModalOpen && !adminModalPushedRef.current) {
      adminModalPushedRef.current = true;
      window.history.pushState({ adminModal: true }, '');

      const handlePopState = () => {
        adminModalPushedRef.current = false;
        setRescheduleModalOpen(false);
        setMembersModalOpen(false);
        setResultsModalOpen(false);
        setRoomModalOpen(false);
        setRejectModalOpen(false);
        setIsPromoteUserModalOpen(false);
        setIsSuperAdminConfirmModalOpen(false);
        setIsReplyModalOpen(false);
        setProfileModalOpen(false);
      };

      window.addEventListener('popstate', handlePopState, { once: true });
      return () => {
        window.removeEventListener('popstate', handlePopState);
      };
    } else if (!isAnyModalOpen && adminModalPushedRef.current) {
      adminModalPushedRef.current = false;
      if (window.history.state?.adminModal) {
        window.history.back();
      }
    }
  }, [
    rescheduleModalOpen,
    membersModalOpen,
    resultsModalOpen,
    roomModalOpen,
    rejectModalOpen,
    isPromoteUserModalOpen,
    isSuperAdminConfirmModalOpen,
    isReplyModalOpen,
    profileModalOpen,
  ]);

  // Super Admin Payment Settings State
  const [paymentSettings, setPaymentSettings] = useState<any>({ upiId: '', upiQrUrl: '' });
  const [newUpiId, setNewUpiId] = useState('');
  const [newQrFile, setNewQrFile] = useState<File | null>(null);
  const [savingPayment, setSavingPayment] = useState(false);
  const [paymentMsg, setPaymentMsg] = useState('');

  // Super Admin Access Control State
  const [adminsList, setAdminsList] = useState<any[]>([]);
  const [loadingAdmins, setLoadingAdmins] = useState(false);
  const [selectedAdminUser, setSelectedAdminUser] = useState<any | null>(null);
  const [editRole, setEditRole] = useState<'ROLE_ADMIN' | 'ROLE_SUPER_ADMIN' | 'ROLE_PLAYER'>('ROLE_ADMIN');
  const [editPermissions, setEditPermissions] = useState<string[]>([]);
  const [savingAdminRole, setSavingAdminRole] = useState(false);

  useEffect(() => {
    if (!currentUser || (currentUser.role !== 'ROLE_ADMIN' && currentUser.role !== 'ROLE_SUPER_ADMIN')) {
      navigate('/');
      return;
    }
    fetchTournaments();
  }, [currentUser, navigate]);

  useEffect(() => {
    if (adminView === 'users' && hasPermission('MANAGE_USERS')) {
      fetchUsers();
    } else if (adminView === 'support' && hasPermission('MANAGE_SUPPORT')) {
      fetchSupportTickets();
    } else if (adminView === 'deposits' && hasPermission('MANAGE_DEPOSITS')) {
      fetchPendingDeposits();
    } else if (adminView === 'withdrawals' && hasPermission('MANAGE_WITHDRAWALS')) {
      fetchPendingWithdrawals();
    } else if (adminView === 'game-verifications' && hasPermission('MANAGE_USERS')) {
      fetchGameVerifications();
    } else if (adminView === 'payment-settings' && isSuperAdmin) {
      fetchPaymentSettings();
    } else if (adminView === 'access-control' && isSuperAdmin) {
      fetchAdmins();
    } else if (adminView === 'tournaments' && hasPermission('MANAGE_TOURNAMENTS')) {
      fetchTournaments();
    }
  }, [adminView, hasPermission, isSuperAdmin]);

  const fetchGameVerifications = async (silent: boolean = false) => {
    if (!silent) {
      setGameVerificationsLoading(true);
      setGameVerificationsError('');
    }
    try {
      const res = await API.get('/admin/game-profile-requests');
      setGameVerifications(res.data);
    } catch (err: any) {
      if (!silent) {
        setGameVerificationsError(err.response?.data?.message || 'Failed to fetch verification requests');
      }
    } finally {
      if (!silent) {
        setGameVerificationsLoading(false);
      }
    }
  };

  const handleApproveGameVerification = async (requestId: string) => {
    if (!window.confirm('Approve these in-game credentials for user?')) return;
    setActionLoading(true);
    try {
      await API.post(`/admin/game-profile-requests/${requestId}/approve`);
      fetchGameVerifications();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to approve verification request');
    } finally {
      setActionLoading(false);
    }
  };

  const handleRejectGameVerification = async (e: React.SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!selectedReqForReject) return;
    setActionLoading(true);
    try {
      await API.post(`/admin/game-profile-requests/${selectedReqForReject.id}/reject?reason=${encodeURIComponent(rejectionReasonInput)}`);
      setRejectModalOpen(false);
      setSelectedReqForReject(null);
      setRejectionReasonInput('');
      fetchGameVerifications();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to reject verification request');
    } finally {
      setActionLoading(false);
    }
  };

  const fetchAllPendingRequests = useCallback(() => {
    if (hasPermission('MANAGE_DEPOSITS')) fetchPendingDeposits(true);
    if (hasPermission('MANAGE_WITHDRAWALS')) fetchPendingWithdrawals(true);
    if (hasPermission('MANAGE_SUPPORT')) fetchSupportTickets(true);
    if (hasPermission('MANAGE_GAME_VERIFICATIONS') || hasPermission('MANAGE_USERS')) fetchGameVerifications(true);
  }, [hasPermission]);

  useEffect(() => {
    const handleAdminRealtimeUpdate = () => {
      fetchTournaments();
      fetchAllPendingRequests();
    };

    window.addEventListener('adminUpdated', handleAdminRealtimeUpdate);
    window.addEventListener('tournamentsUpdated', fetchTournaments);

    // Initial fetch of all pending request counts on mount
    fetchAllPendingRequests();

    // Regular interval to keep pending request counts real-time and visible
    const pollInterval = setInterval(() => {
      fetchAllPendingRequests();
    }, 12000);

    return () => {
      window.removeEventListener('adminUpdated', handleAdminRealtimeUpdate);
      window.removeEventListener('tournamentsUpdated', fetchTournaments);
      clearInterval(pollInterval);
    };
  }, [currentUser, fetchAllPendingRequests]);

  const lastCountsRef = useRef<{ deposits: number; withdrawals: number; support: number; verifications: number } | null>(null);

  useEffect(() => {
    const currentCounts = {
      deposits: pendingDeposits.length,
      withdrawals: pendingWithdrawals.length,
      support: supportTickets.filter(t => t.status === 'Pending').length,
      verifications: gameVerifications.length
    };

    if (lastCountsRef.current !== null) {
      if (currentCounts.deposits > lastCountsRef.current.deposits) {
        sendAppNotification('New Deposit Request 💰', {
          body: `${currentCounts.deposits} deposit verification request(s) awaiting action.`,
          url: '/admin/dashboard',
          tag: 'admin-deposit'
        });
      }
      if (currentCounts.withdrawals > lastCountsRef.current.withdrawals) {
        sendAppNotification('New Withdrawal Request 💸', {
          body: `${currentCounts.withdrawals} withdrawal payout request(s) awaiting approval.`,
          url: '/admin/dashboard',
          tag: 'admin-withdrawal'
        });
      }
      if (currentCounts.support > lastCountsRef.current.support) {
        sendAppNotification('New Support Ticket 💬', {
          body: `${currentCounts.support} pending support ticket(s) awaiting reply.`,
          url: '/admin/dashboard',
          tag: 'admin-support'
        });
      }
      if (currentCounts.verifications > lastCountsRef.current.verifications) {
        sendAppNotification('Game Profile Verification 🎮', {
          body: `${currentCounts.verifications} in-game profile credential request(s) awaiting review.`,
          url: '/admin/dashboard',
          tag: 'admin-verification'
        });
      }
    }

    lastCountsRef.current = currentCounts;
  }, [pendingDeposits.length, pendingWithdrawals.length, supportTickets, gameVerifications.length]);

  const fetchPaymentSettings = async () => {
    try {
      const data = await getPublicPaymentSettings();
      setPaymentSettings(data);
      setNewUpiId(data.upiId || '');
    } catch (err) {
      console.error(err);
    }
  };

  const handleSavePaymentSettings = async (e: React.SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    setSavingPayment(true);
    setPaymentMsg('');
    try {
      const formData = new FormData();
      if (newUpiId) formData.append('upiId', newUpiId);
      if (newQrFile) formData.append('qrImage', newQrFile);

      const updated = await updatePaymentSettings(formData);
      setPaymentSettings(updated);
      setPaymentMsg('Payment QR Code & Merchant UPI ID updated successfully!');
      setNewQrFile(null);
    } catch (err: any) {
      setPaymentMsg(err.response?.data?.message || 'Failed to update payment settings');
    } finally {
      setSavingPayment(false);
    }
  };

  const fetchAdmins = async () => {
    setLoadingAdmins(true);
    try {
      const data = await getAllAdmins();
      setAdminsList(data);
    } catch (err) {
      console.error(err);
    } finally {
      setLoadingAdmins(false);
    }
  };

  const handleOpenEditAdminModal = (user: any) => {
    setSelectedAdminUser(user);
    setEditRole(user.role === 'ROLE_SUPER_ADMIN' ? 'ROLE_SUPER_ADMIN' : 'ROLE_ADMIN');
    setEditPermissions(user.permissions ? user.permissions.split(',') : ['MANAGE_TOURNAMENTS', 'MANAGE_DEPOSITS', 'MANAGE_WITHDRAWALS', 'MANAGE_USERS', 'MANAGE_SUPPORT']);
  };

  const togglePermission = (perm: string) => {
    if (editPermissions.includes(perm)) {
      setEditPermissions(editPermissions.filter(p => p !== perm));
    } else {
      setEditPermissions([...editPermissions, perm]);
    }
  };

  const handleSaveAdminRoleAndPermissions = async () => {
    if (!selectedAdminUser) return;
    setSavingAdminRole(true);
    try {
      const permsStr = editPermissions.join(',');
      const res = await updateUserRoleAndPermissions(selectedAdminUser.id, editRole, permsStr);
      if (res?.requiresConfirmation) {
        setSuperAdminConfirmUser(selectedAdminUser);
        setSuperAdminConfirmMsg(res.message);
        setIsSuperAdminConfirmModalOpen(true);
        setSelectedAdminUser(null);
      } else {
        fetchAdmins();
        fetchUsers();
        setSelectedAdminUser(null);
        alert('Admin permissions updated successfully!');
      }
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to update admin permissions');
    } finally {
      setSavingAdminRole(false);
    }
  };

  const handleConfirmSuperAdminPromotion = async (e: React.SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!superAdminConfirmUser || !inputConfirmationCode.trim()) return;
    setConfirmingSuperAdmin(true);
    setConfirmError('');
    try {
      const res = await confirmSuperAdminPromotion(superAdminConfirmUser.id, inputConfirmationCode.trim());
      alert(res.message || 'Super Admin privileges authorized and granted successfully!');
      setIsSuperAdminConfirmModalOpen(false);
      setSuperAdminConfirmUser(null);
      setInputConfirmationCode('');
      fetchAdmins();
      fetchUsers();
    } catch (err: any) {
      setConfirmError(err.response?.data?.message || 'Failed to authorize Super Admin. Please verify the code.');
    } finally {
      setConfirmingSuperAdmin(false);
    }
  };

  const fetchPendingDeposits = async (silent: boolean = false) => {
    if (!silent) {
      setDepositsLoading(true);
      setDepositsError('');
    }
    try {
      const data = await getPendingDeposits();
      setPendingDeposits(data);
    } catch (err: any) {
      if (!silent) {
        setDepositsError(err.response?.data?.message || 'Failed to fetch pending deposits');
      }
    } finally {
      if (!silent) {
        setDepositsLoading(false);
      }
    }
  };

  const handleVerifyDeposit = async (transactionId: string, approve: boolean) => {
    setActionLoading(true);
    try {
      await verifyPendingDeposit(transactionId, approve);
      alert(approve ? 'Deposit approved successfully!' : 'Deposit rejected.');
      fetchPendingDeposits();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to update deposit verification status');
    } finally {
      setActionLoading(false);
    }
  };

  const fetchPendingWithdrawals = async (silent: boolean = false) => {
    if (!silent) {
      setWithdrawalsLoading(true);
      setWithdrawalsError('');
    }
    try {
      const data = await getPendingWithdrawals();
      setPendingWithdrawals(data);
    } catch (err: any) {
      if (!silent) {
        setWithdrawalsError(err.response?.data?.message || 'Failed to fetch pending withdrawals');
      }
    } finally {
      if (!silent) {
        setWithdrawalsLoading(false);
      }
    }
  };

  const handleVerifyWithdrawal = async (transactionId: string, approve: boolean) => {
    setActionLoading(true);
    try {
      await verifyPendingWithdrawal(transactionId, approve);
      alert(approve ? 'Withdrawal approved successfully!' : 'Withdrawal rejected.');
      fetchPendingWithdrawals();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to update withdrawal status');
    } finally {
      setActionLoading(false);
    }
  };

  const fetchTournaments = async () => {
    setLoading(true);
    try {
      const data = await getAllTournaments();
      setTournaments(data);
    } catch (err) {
      console.error(err);
    } finally {
      setLoading(false);
    }
  };

  const fetchUsers = async () => {
    setUsersLoading(true);
    setUsersError('');
    try {
      const data = await getAllUsers();
      setUsersList(data);
    } catch (err: any) {
      setUsersError(err.response?.data?.message || 'Failed to fetch users');
    } finally {
      setUsersLoading(false);
    }
  };

  const fetchSupportTickets = async (silent: boolean = false) => {
    if (!silent) {
      setSupportLoading(true);
      setSupportError('');
    }
    try {
      const data = await getAdminSupportTickets();
      setSupportTickets(data);
    } catch (err: any) {
      if (!silent) {
        setSupportError(err.response?.data?.message || 'Failed to fetch support tickets');
      }
    } finally {
      if (!silent) {
        setSupportLoading(false);
      }
    }
  };

  const handleSendReply = async (e: React.SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!replyText.trim() || !selectedTicket) return;
    setActionLoading(true);
    try {
      await replyToSupportTicket(selectedTicket.id, replyText);
      setIsReplyModalOpen(false);
      setReplyText('');
      setSelectedTicket(null);
      fetchSupportTickets();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to send reply');
    } finally {
      setActionLoading(false);
    }
  };

  const handleBlockUser = async (userId: string) => {
    if (!window.confirm("Are you sure you want to block this user? They will be locked out of their account.")) return;
    try {
      await blockUser(userId);
      fetchUsers();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to block user');
    }
  };

  const handleUnblockUser = async (userId: string) => {
    if (!window.confirm("Are you sure you want to unblock this user?")) return;
    try {
      await unblockUser(userId);
      fetchUsers();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to unblock user');
    }
  };

  const handleDeleteUser = async (userId: string) => {
    if (!window.confirm("Are you sure you want to permanently delete this user's account? This action is irreversible.")) return;
    try {
      await deleteUser(userId);
      fetchUsers();
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to delete user');
    }
  };

  const handleViewUserProfile = async (user: any) => {
    setSelectedProfileUser(user);
    setProfileModalOpen(true);
    setLoadingProfileDetails(true);
    setProfileWallet(null);
    setProfileTransactions([]);
    setProfileTournaments([]);

    try {
      const [walletData, transactionsData, tournamentsData] = await Promise.all([
        getUserWalletBalance(user.id),
        getUserTransactionHistory(user.id),
        getUserRegisteredTournaments(user.id)
      ]);

      setProfileWallet(walletData);
      setProfileTransactions(transactionsData);
      setProfileTournaments(tournamentsData);
    } catch (err) {
      console.error("Failed to load user profile details for admin", err);
    } finally {
      setLoadingProfileDetails(false);
    }
  };

  const handleSelectTournament = async (tournament: any) => {
    setSelectedTournament(tournament);
    setLoadingRegistrations(true);
    try {
      const data = await getRegistrationsForTournament(tournament.id);
      setRegistrations(data);
    } catch (err) {
      console.error(err);
    } finally {
      setLoadingRegistrations(false);
    }
  };

  const handleCancelTournament = async () => {
    if (!window.confirm("Are you sure you want to cancel this tournament? All registered captains will be automatically refunded their entry fees to their wallet.")) return;
    setActionLoading(true);
    setActionError('');
    try {
      const data = await cancelTournament(selectedTournament.id);
      setSelectedTournament(data);
      fetchTournaments(); // refresh list
    } catch (err: any) {
      setActionError(err.response?.data?.message || 'Failed to cancel tournament');
    } finally {
      setActionLoading(false);
    }
  };

  const handleDeleteTournament = async (tournamentId: string) => {
    if (!window.confirm("Are you sure you want to permanently delete this tournament? Any registered captains will be automatically refunded their entry fees to their wallet.")) return;
    setActionLoading(true);
    setActionError('');
    try {
      await deleteTournament(tournamentId);
      setSelectedTournament(null);
      fetchTournaments(); // refresh list
    } catch (err: any) {
      setActionError(err.response?.data?.message || 'Failed to delete tournament');
    } finally {
      setActionLoading(false);
    }
  };

  const handleReschedule = async () => {
    if (!newMatchTiming) return;
    setActionLoading(true);
    setActionError('');
    try {
      const formattedTiming = newMatchTiming.length === 16 ? newMatchTiming + ':00' : newMatchTiming;
      const data = await rescheduleTournament(selectedTournament.id, formattedTiming);
      setSelectedTournament(data);
      setRescheduleModalOpen(false);
      fetchTournaments(); // refresh list
    } catch (err: any) {
      setActionError(err.response?.data?.message || 'Failed to reschedule tournament');
    } finally {
      setActionLoading(false);
    }
  };

  const handleViewMembers = async (team: any) => {
    setSelectedTeam(team);
    setMembersModalOpen(true);
    setLoadingMembers(true);
    try {
      const data = await getTeamMembers(team.teamId);
      setTeamMembers(data);
    } catch (err) {
      console.error("Failed to load members", err);
    } finally {
      setLoadingMembers(false);
    }
  };

  const openResultsModal = () => {
    const initialKills: { [key: string]: number } = {};
    let first = '';
    let second = '';
    let third = '';

    registrations.forEach(r => {
      initialKills[r.teamId] = r.kills || 0;
      if (r.placement === 1) first = r.teamId;
      if (r.placement === 2) second = r.teamId;
      if (r.placement === 3) third = r.teamId;
    });

    setTeamKills(initialKills);
    setFirstPlaceTeamId(first);
    setSecondPlaceTeamId(second);
    setThirdPlaceTeamId(third);
    setResultsModalOpen(true);
  };

  const handleSubmitResults = async () => {
    setActionLoading(true);
    setActionError('');
    try {
      const payload = {
        firstPlaceTeamId: firstPlaceTeamId || null,
        secondPlaceTeamId: secondPlaceTeamId || null,
        thirdPlaceTeamId: thirdPlaceTeamId || null,
        teamKills: teamKills
      };
      const updatedTournament = await updateTournamentResults(selectedTournament.id, payload);
      setSelectedTournament(updatedTournament);

      const updatedRegs = await getRegistrationsForTournament(selectedTournament.id);
      setRegistrations(updatedRegs);

      setResultsModalOpen(false);
      fetchTournaments();
    } catch (err: any) {
      setActionError(err.response?.data?.message || 'Failed to update results');
    } finally {
      setActionLoading(false);
    }
  };

  const handleRemoveTeam = async (teamId: string, teamName: string) => {
    if (!window.confirm(`Are you sure you want to remove team ${teamName} from this tournament?`)) return;
    try {
      await removeTeamFromTournament(selectedTournament.id, teamId);
      setRegistrations(registrations.filter(r => r.teamId !== teamId));
    } catch (err: any) {
      alert(err.response?.data?.message || 'Failed to remove team');
    }
  };

  const isKillOnly = selectedTournament &&
    (!selectedTournament.firstPrize || Number(selectedTournament.firstPrize) === 0) &&
    (!selectedTournament.secondPrize || Number(selectedTournament.secondPrize) === 0) &&
    (!selectedTournament.thirdPrize || Number(selectedTournament.thirdPrize) === 0);

  const activeTournaments = tournaments.filter(t => t.status !== 'Finished' && t.status !== 'Cancelled');
  const historyTournaments = tournaments.filter(t => t.status === 'Finished' || t.status === 'Cancelled')
    .sort((a, b) => new Date(b.matchTiming || b.updatedAt || 0).getTime() - new Date(a.matchTiming || a.updatedAt || 0).getTime());

  const displayedTournaments = tab === 'active' ? activeTournaments : historyTournaments;

  const pendingTicketsCount = supportTickets.filter(t => t.status === 'Pending').length;

  const renderRedDotBadge = (count: number) => {
    if (count <= 0) return null;
    return (
      <span className="flex items-center gap-1.5 ml-2" title={`${count} pending request${count > 1 ? 's' : ''}`}>
        <span className="relative flex h-2.5 w-2.5">
          <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-secondary opacity-80"></span>
          <span className="relative inline-flex rounded-full h-2.5 w-2.5 bg-secondary shadow-red-sm"></span>
        </span>
        <span className="px-1.5 py-0.5 rounded-full bg-secondary/20 border border-secondary/40 text-secondary text-[10px] font-extrabold leading-none">
          {count}
        </span>
      </span>
    );
  };

  return (
    <div className="flex flex-col min-h-[calc(100vh-4rem)] bg-background">

      {/* Admin Header */}
      <div className="bg-card border-b border-borderColor py-8">
        <div className="max-w-7xl mx-auto px-4 sm:px-6">
          <div className="flex flex-wrap items-center justify-between gap-3 mb-4">
            <div className="flex items-center gap-2 font-bold tracking-widest text-xs uppercase">
              <ShieldAlert size={14} className="text-secondary" /> 
              <span className="text-secondary">System Administration</span>
              {isSuperAdmin ? (
                <span className="bg-gradient-to-r from-gold to-[#FFA500] text-black px-2.5 py-0.5 rounded text-[10px] font-extrabold uppercase tracking-wider shadow-gold-sm">
                  ★ Super Admin (Developer Control)
                </span>
              ) : (
                <span className="bg-elevated border border-borderColor text-primary px-2.5 py-0.5 rounded text-[10px] font-extrabold uppercase tracking-wider">
                  Sub-Admin
                </span>
              )}
            </div>

            <div className="flex items-center gap-2">
              {notificationPermission !== 'granted' ? (
                <button
                  onClick={async () => {
                    const ok = await requestNotificationPermission();
                    if (ok) {
                      setNotificationPermission('granted');
                      playNotificationSound();
                    }
                  }}
                  className="flex items-center gap-1.5 px-3 py-1 rounded-full bg-secondary/20 border border-secondary/40 text-secondary text-xs font-bold hover:bg-secondary/30 transition-all cursor-pointer shadow-red-sm animate-pulse"
                  title="Click to enable sound & desktop/phone alerts for incoming admin requests"
                >
                  <Bell size={13} /> Enable Audio Alerts
                </button>
              ) : (
                <button
                  onClick={() => playNotificationSound()}
                  className="flex items-center gap-1.5 px-3 py-1 rounded-full bg-emerald-500/15 border border-emerald-500/30 text-emerald-400 text-xs font-semibold hover:bg-emerald-500/25 transition-all cursor-pointer"
                  title="Alerts enabled! Click to test notification chime sound"
                >
                  <Volume2 size={13} /> Audio Alerts Active (Test Sound)
                </button>
              )}
            </div>
          </div>
          <div className="flex flex-col md:flex-row md:items-end justify-between gap-6">
            <div>
              <h1 className="text-4xl font-display font-bold text-white mb-2">
                {adminView === 'tournaments'
                  ? 'Tournament Manager'
                  : adminView === 'arenas'
                    ? 'Arena Championship Manager'
                    : adminView === 'users'
                      ? 'User Directory'
                      : adminView === 'support'
                        ? 'Customer Support Tickets'
                        : adminView === 'deposits'
                          ? 'Pending Deposits Approval'
                          : adminView === 'withdrawals'
                            ? 'Pending Withdrawals Approval'
                            : adminView === 'payment-settings'
                              ? 'UPI QR & Merchant Payment Configuration'
                              : 'Sub-Admin Access & Permissions Control'}
              </h1>
              <p className="text-textSecondary text-sm max-w-xl">
                {adminView === 'tournaments'
                  ? 'Oversee all active and upcoming tournaments. Select a tournament to view registered teams and manage brackets.'
                  : adminView === 'arenas'
                    ? 'Create multi-round Arena championships with Home posters, run the Mode & Lobby Calculator, shuffle brackets, verify scores, and track elimination standings.'
                    : adminView === 'users'
                      ? 'Monitor user registration data, check activity statuses, and view player in-game identities.'
                      : adminView === 'support'
                        ? 'Manage customer complaints and help requests. Select a ticket to view details and reply.'
                        : adminView === 'deposits'
                          ? 'Review manual UPI deposit requests. Verify transaction UTR references with your bank account, then approve or reject.'
                          : adminView === 'withdrawals'
                            ? 'Review user withdrawal requests and approve or reject payouts.'
                            : adminView === 'payment-settings'
                              ? 'Super Admin Only: Dynamically update the platform deposit Merchant UPI ID and upload custom QR Code images.'
                              : 'Super Admin Only: Create and manage Sub-Admins, assigning specific feature permissions.'}
              </p>
            </div>
            {adminView === 'tournaments' && (
              <Link to="/admin/tournaments/create" className="btn-primary flex items-center gap-2 flex-shrink-0">
                <Trophy size={16} /> Create New Tournament
              </Link>
            )}
          </div>

          {/* View Toggle Tabs */}
          <div className="flex gap-4 mt-6 border-b border-borderColor pb-0 overflow-x-auto hide-scrollbar">
            {hasPermission('MANAGE_TOURNAMENTS') && (
              <button
                onClick={() => setAdminView('tournaments')}
                className={`px-4 py-2.5 text-xs sm:text-sm font-bold tracking-wider transition-all relative whitespace-nowrap cursor-pointer ${adminView === 'tournaments' ? 'text-primary border-b-2 border-primary' : 'text-textSecondary hover:text-white'}`}
              >
                Tournaments
              </button>
            )}
            {(hasPermission('MANAGE_TOURNAMENTS') || hasPermission('MANAGE_ARENAS')) && (
              <button
                onClick={() => setAdminView('arenas')}
                className={`px-4 py-2.5 text-xs sm:text-sm font-bold tracking-wider transition-all relative whitespace-nowrap cursor-pointer ${adminView === 'arenas' ? 'text-primary border-b-2 border-primary' : 'text-textSecondary hover:text-white'}`}
              >
                Arenas
              </button>
            )}
            {hasPermission('MANAGE_USERS') && (
              <button
                onClick={() => setAdminView('users')}
                className={`px-4 py-2.5 text-xs sm:text-sm font-bold tracking-wider transition-all relative whitespace-nowrap cursor-pointer ${adminView === 'users' ? 'text-primary border-b-2 border-primary' : 'text-textSecondary hover:text-white'}`}
              >
                Users & Activity
              </button>
            )}
            {hasPermission('MANAGE_SUPPORT') && (
              <button
                onClick={() => setAdminView('support')}
                className={`px-4 py-2.5 text-xs sm:text-sm font-bold tracking-wider transition-all relative whitespace-nowrap flex items-center cursor-pointer ${adminView === 'support' ? 'text-primary border-b-2 border-primary' : 'text-textSecondary hover:text-white'}`}
              >
                Support Tickets
                {renderRedDotBadge(pendingTicketsCount)}
              </button>
            )}
            {hasPermission('MANAGE_DEPOSITS') && (
              <button
                onClick={() => setAdminView('deposits')}
                className={`px-4 py-2.5 text-xs sm:text-sm font-bold tracking-wider transition-all relative whitespace-nowrap flex items-center cursor-pointer ${adminView === 'deposits' ? 'text-primary border-b-2 border-primary' : 'text-textSecondary hover:text-white'}`}
              >
                Pending Deposits
                {renderRedDotBadge(pendingDeposits.length)}
              </button>
            )}
            {hasPermission('MANAGE_WITHDRAWALS') && (
              <button
                onClick={() => setAdminView('withdrawals')}
                className={`px-4 py-2.5 text-xs sm:text-sm font-bold tracking-wider transition-all relative whitespace-nowrap flex items-center cursor-pointer ${adminView === 'withdrawals' ? 'text-primary border-b-2 border-primary' : 'text-textSecondary hover:text-white'}`}
              >
                Pending Withdrawals
                {renderRedDotBadge(pendingWithdrawals.length)}
              </button>
            )}

            {(hasPermission('MANAGE_GAME_VERIFICATIONS') || hasPermission('MANAGE_USERS')) && (
              <button
                onClick={() => setAdminView('game-verifications')}
                className={`px-4 py-2.5 text-xs sm:text-sm font-bold tracking-wider transition-all relative whitespace-nowrap flex items-center cursor-pointer ${adminView === 'game-verifications' ? 'text-primary border-b-2 border-primary' : 'text-textSecondary hover:text-white'}`}
              >
                Game Profile Verifications
                {renderRedDotBadge(gameVerifications.length)}
              </button>
            )}

            {isSuperAdmin && (
              <>
                <button
                  onClick={() => setAdminView('payment-settings')}
                  className={`px-4 py-2.5 text-xs sm:text-sm font-bold tracking-wider transition-all relative whitespace-nowrap cursor-pointer text-gold ${adminView === 'payment-settings' ? 'text-gold border-b-2 border-gold shadow-gold-sm' : 'text-gold/70 hover:text-gold'}`}
                >
                  ★ UPI QR & Settings
                </button>
                <button
                  onClick={() => setAdminView('access-control')}
                  className={`px-4 py-2.5 text-xs sm:text-sm font-bold tracking-wider transition-all relative whitespace-nowrap cursor-pointer text-gold ${adminView === 'access-control' ? 'text-gold border-b-2 border-gold shadow-gold-sm' : 'text-gold/70 hover:text-gold'}`}
                >
                  ★ Sub-Admin Access Control
                </button>
              </>
            )}
          </div>
        </div>
      </div>

      {((adminView === 'tournaments' && !hasPermission('MANAGE_TOURNAMENTS')) ||
        (adminView === 'arenas' && !hasPermission('MANAGE_TOURNAMENTS') && !hasPermission('MANAGE_ARENAS')) ||
        (adminView === 'users' && !hasPermission('MANAGE_USERS')) ||
        (adminView === 'support' && !hasPermission('MANAGE_SUPPORT')) ||
        (adminView === 'deposits' && !hasPermission('MANAGE_DEPOSITS')) ||
        (adminView === 'withdrawals' && !hasPermission('MANAGE_WITHDRAWALS')) ||
        (adminView === 'payment-settings' && !isSuperAdmin) ||
        (adminView === 'access-control' && !isSuperAdmin)) ? (
        <div className="flex-grow max-w-4xl mx-auto w-full px-6 py-16 flex flex-col items-center justify-center text-center">
          <div className="glass-panel p-10 max-w-lg w-full border border-secondary/30 bg-secondary/5 shadow-2xl flex flex-col items-center">
            <ShieldAlert size={48} className="text-secondary mb-4" />
            <h3 className="text-2xl font-bold font-display text-white mb-2">Access Restricted</h3>
            <p className="text-textSecondary text-sm mb-6">
              You do not have permission to access the <strong>{adminView}</strong> module. Please contact the Super Admin to request feature permissions.
            </p>
            <button
              onClick={() => setAdminView(getInitialAdminView())}
              className="btn-primary py-2.5 px-6 font-bold text-xs"
            >
              Go to Allowed Module
            </button>
          </div>
        </div>
      ) : adminView === 'arenas' ? (
        <AdminArenasTab />
      ) : adminView === 'tournaments' ? (
        <div className="flex-grow max-w-7xl mx-auto w-full px-6 py-8 flex flex-col md:flex-row gap-8">

          {/* Left Column: Tournament List */}
          <div className="w-full md:w-1/3 flex flex-col space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="text-white font-display font-bold text-xl">Tournament Manager</h3>
              <button onClick={fetchTournaments} className="text-textSecondary hover:text-white transition-colors">
                <RefreshCw size={16} />
              </button>
            </div>

            <div className="flex border-b border-borderColor bg-elevated/10 rounded-lg p-1">
              <button
                onClick={() => { setTab('active'); setSelectedTournament(null); }}
                className={`flex-1 text-center py-2 text-xs font-bold uppercase tracking-wider rounded-md transition-all ${tab === 'active' ? 'bg-primary text-black' : 'text-textSecondary hover:text-white'}`}
              >
                Active
              </button>
              <button
                onClick={() => { setTab('history'); setSelectedTournament(null); }}
                className={`flex-1 text-center py-2 text-xs font-bold uppercase tracking-wider rounded-md transition-all ${tab === 'history' ? 'bg-primary text-black' : 'text-textSecondary hover:text-white'}`}
              >
                History
              </button>
            </div>

            <div className="relative">
              <Search className="absolute left-3 top-1/2 -translate-y-1/2 text-textSecondary" size={16} />
              <input type="text" placeholder="Search tournaments..." className="input-field pl-10 py-2 text-sm" />
            </div>

            <div className="space-y-3">
              {loading ? (
                <LoadingSpinner size={32} text="Loading tournaments..." />
              ) : displayedTournaments.length === 0 ? (
                <p className="text-textSecondary text-sm text-center py-4">No tournaments found.</p>
              ) : (() => {
                const { slice: pagedTourns, currentPage } = paginateItems(displayedTournaments, adminTournListPage, 8);
                return (
                  <>
                    <div className="space-y-3">
                      {pagedTourns.map(t => (
                        <button
                          key={t.id}
                          onClick={() => handleSelectTournament(t)}
                          className={`w-full text-left p-4 rounded-xl border transition-all ${selectedTournament?.id === t.id ? 'bg-primary/10 border-primary text-white' : 'bg-elevated/30 border-borderColor/60 hover:border-borderColor text-textSecondary hover:text-white'}`}
                        >
                          <div className="font-bold font-display mb-1 truncate">{t.name}</div>
                          <div className="flex items-center justify-between text-xs">
                            <span className="flex items-center gap-1"><Users size={12} /> {t.gameMode}</span>
                            <span className={t.status === 'Upcoming' ? 'text-emerald-400' : t.status === 'Finished' ? 'text-blue-400' : t.status === 'Cancelled' ? 'text-secondary' : 'text-primary'}>
                              {t.status}
                            </span>
                          </div>
                        </button>
                      ))}
                    </div>
                    <Pagination currentPage={currentPage} totalItems={displayedTournaments.length} pageSize={8} onPageChange={setAdminTournListPage} />
                  </>
                );
              })()}
            </div>
          </div>

          {/* Right Column: Registrations Details */}
          <div className="w-full md:w-2/3">
            {!selectedTournament ? (
              <div className="h-full min-h-[400px] border border-dashed border-borderColor rounded-2xl flex flex-col items-center justify-center text-textSecondary bg-elevated/10">
                <Trophy size={48} className="text-white/10 mb-4" />
                <p>Select a tournament from the list to view its registrations.</p>
              </div>
            ) : (
              <motion.div
                initial={{ opacity: 0, scale: 0.98 }}
                animate={{ opacity: 1, scale: 1 }}
                key={selectedTournament.id}
                className="glass-panel p-6"
              >
                <div className="border-b border-borderColor pb-6 mb-6">
                  <div className="flex justify-between items-start mb-2">
                    <h2 className="text-2xl font-bold font-display text-white">{selectedTournament.name}</h2>
                    <div className="flex gap-2 flex-wrap">
                      {selectedTournament.status !== 'Finished' && selectedTournament.status !== 'Cancelled' && (
                        <>
                          <button
                            onClick={openRoomCredentialsModal}
                            disabled={actionLoading}
                            className="text-xs font-semibold px-3 py-1.5 rounded bg-emerald-500/20 hover:bg-emerald-500/30 border border-emerald-500/30 text-emerald-400 transition-colors flex items-center gap-1 cursor-pointer"
                          >
                            <Key size={12} /> Set Room ID & PWD
                          </button>
                          <button
                            onClick={() => openResultsModal()}
                            disabled={actionLoading}
                            className="text-xs font-semibold px-3 py-1.5 rounded bg-primary/20 hover:bg-primary/30 border border-primary/30 text-primary transition-colors flex items-center gap-1 cursor-pointer"
                          >
                            <Trophy size={12} /> Update Results
                          </button>
                          <button
                            onClick={() => setRescheduleModalOpen(true)}
                            disabled={actionLoading}
                            className="text-xs font-semibold px-3 py-1.5 rounded bg-elevated hover:bg-card border border-borderColor text-white transition-colors cursor-pointer"
                          >
                            Reschedule
                          </button>
                          <button
                            onClick={handleCancelTournament}
                            disabled={actionLoading}
                            className="text-xs font-semibold px-3 py-1.5 rounded bg-secondary/15 hover:bg-secondary/20 border border-secondary/30 text-secondary transition-colors disabled:opacity-50 cursor-pointer"
                          >
                            Cancel Tournament
                          </button>
                        </>
                      )}
                      <button
                        onClick={() => handleDeleteTournament(selectedTournament.id)}
                        disabled={actionLoading}
                        className="text-xs font-semibold px-3 py-1.5 rounded bg-secondary/20 hover:bg-secondary/30 border border-secondary/30 text-secondary transition-colors flex items-center gap-1 cursor-pointer"
                        title="Delete tournament permanently"
                      >
                        <Trash2 size={12} /> Delete Tournament
                      </button>
                    </div>
                  </div>

                  {selectedTournament.roomId && (
                    <div className="mb-4 bg-emerald-500/10 border border-emerald-500/20 rounded-lg p-3 flex items-center justify-between text-xs">
                      <div className="flex items-center gap-2 text-emerald-400 font-semibold">
                        <Key size={14} /> Active Room Credentials Set:
                        <span className="font-mono text-white font-bold ml-1">ID: {selectedTournament.roomId}</span>
                        <span className="text-white/40">|</span>
                        <span className="font-mono text-primary font-bold">PWD: {selectedTournament.roomPassword}</span>
                      </div>
                      <button onClick={openRoomCredentialsModal} className="text-emerald-400 hover:text-white font-bold underline cursor-pointer text-[11px]">
                        Edit Credentials
                      </button>
                    </div>
                  )}

                  {actionError && (
                    <div className="mb-4 text-xs text-secondary bg-secondary/15 border border-secondary/30 p-2 rounded">
                      {actionError}
                    </div>
                  )}

                  <div className="flex flex-wrap items-center gap-4 text-sm text-textSecondary mt-4">
                    <div className="bg-card px-3 py-1 rounded-full border border-borderColor/60">{selectedTournament.gameMode}</div>
                    <div className="bg-card px-3 py-1 rounded-full border border-borderColor/60">{selectedTournament.gameMap}</div>
                    <div className="bg-card px-3 py-1 rounded-full border border-borderColor/60 flex items-center gap-1">Prize: <span className="text-primary font-bold">₹{selectedTournament.prizePool}</span></div>
                    {selectedTournament.firstPrize > 0 && <div className="bg-card px-3 py-1 rounded-full border border-[#FFD700]/30 flex items-center gap-1 text-[#FFD700]"><Trophy size={14} /> 1st: ₹{selectedTournament.firstPrize}</div>}
                    {selectedTournament.secondPrize > 0 && <div className="bg-card px-3 py-1 rounded-full border border-[#C0C0C0]/30 flex items-center gap-1 text-[#C0C0C0]"><Trophy size={14} /> 2nd: ₹{selectedTournament.secondPrize}</div>}
                    {selectedTournament.thirdPrize > 0 && <div className="bg-card px-3 py-1 rounded-full border border-[#CD7F32]/30 flex items-center gap-1 text-[#CD7F32]"><Trophy size={14} /> 3rd: ₹{selectedTournament.thirdPrize}</div>}
                    {selectedTournament.perKillPrize > 0 && <div className="bg-card px-3 py-1 rounded-full border border-borderColor flex items-center gap-1 text-white"><span className="text-[10px] font-bold">KILL</span> ₹{selectedTournament.perKillPrize}</div>}

                    {selectedTournament.matchTiming && (
                      <div className="bg-primary/10 text-primary px-3 py-1 rounded-full border border-primary/20 flex items-center gap-1">
                        <Calendar size={14} /> {new Date(selectedTournament.matchTiming).toLocaleString()}
                      </div>
                    )}
                    {selectedTournament.status === 'Cancelled' && (
                      <div className="bg-secondary/15 text-secondary px-3 py-1 rounded-full border border-secondary/30 font-bold uppercase tracking-wider text-xs flex items-center gap-1">
                        <AlertCircle size={14} /> Cancelled
                      </div>
                    )}
                  </div>
                </div>

                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 mb-4">
                  <h3 className="text-lg font-bold font-display text-white flex items-center gap-2">
                    <Users className="text-primary" size={20} />
                    Registered Teams / Players ({registrations.length})
                  </h3>
                  <div className="relative w-full sm:w-72">
                    <Search className="absolute left-3 top-1/2 -translate-y-1/2 text-textSecondary" size={16} />
                    <input
                      type="text"
                      placeholder="Search player, UID, or team..."
                      className="input-field pl-10 py-1.5 text-xs bg-card"
                      value={regSearchQuery}
                      onChange={e => setRegSearchQuery(e.target.value)}
                    />
                  </div>
                </div>

                {loadingRegistrations ? (
                  <div className="flex flex-col items-center justify-center py-20">
                    <motion.img
                      src={logo}
                      alt="Loading..."
                      animate={{ rotate: 360 }}
                      transition={{ repeat: Infinity, duration: 1.5, ease: "linear" }}
                      className="w-12 h-12 object-contain mb-4"
                    />
                    <p className="text-textSecondary animate-pulse">Fetching registrations...</p>
                  </div>
                ) : registrations.length === 0 ? (
                  <div className="text-center py-12 bg-elevated/20 rounded-xl border border-borderColor/60">
                    <p className="text-textSecondary">No teams have registered for this tournament yet.</p>
                  </div>
                ) : (() => {
                  const filteredRegs = registrations.filter((reg) => {
                    if (!regSearchQuery.trim()) return true;
                    const q = regSearchQuery.toLowerCase().trim();
                    const teamMatch = reg.teamName && reg.teamName.toLowerCase().includes(q);
                    const captainNameMatch = reg.captainGameName && reg.captainGameName.toLowerCase().includes(q);
                    const captainUidMatch = reg.captainFreeFireUid && reg.captainFreeFireUid.toLowerCase().includes(q);
                    const memberMatch = reg.members && reg.members.some((m: any) =>
                      (m.gameName && m.gameName.toLowerCase().includes(q)) ||
                      (m.freeFireUid && m.freeFireUid.toLowerCase().includes(q))
                    );
                    return teamMatch || captainNameMatch || captainUidMatch || memberMatch;
                  });
                  const { slice: pagedRegs, currentPage } = paginateItems(filteredRegs, adminRegPage, 12);
                  return (
                    <div className="space-y-3">
                      <div className="overflow-x-auto">
                        <table className="w-full text-left border-collapse">
                          <thead>
                            <tr className="border-b border-borderColor text-textSecondary text-xs uppercase tracking-wider">
                              <th className="py-3 px-4">Team</th>
                              <th className="py-3 px-4">Captain / Player</th>
                              <th className="py-3 px-4">Registered Date</th>
                              <th className="py-3 px-4 text-center">Rank</th>
                              <th className="py-3 px-4 text-center">Kills</th>
                              <th className="py-3 px-4 text-right">Actions</th>
                            </tr>
                          </thead>
                          <tbody>
                            {pagedRegs.map((reg) => (
                              <tr key={reg.id} className="border-b border-borderColor/60 hover:bg-white/5 transition-colors">
                                <td className="py-4 px-4">
                                  <div className="flex items-center gap-3">
                                    <div className="w-8 h-8 rounded bg-elevated border border-borderColor overflow-hidden flex-shrink-0">
                                      {reg.teamLogoUrl ? (
                                        <img src={getImageUrl(reg.teamLogoUrl)} alt="logo" className="w-full h-full object-cover" />
                                      ) : (
                                        <Users size={16} className="text-textSecondary m-auto mt-2" />
                                      )}
                                    </div>
                                    <span className="font-bold text-white">{reg.teamName}</span>
                                  </div>
                                </td>
                                <td className="py-4 px-4">
                                  <div className="flex flex-col">
                                    <span className="text-sm font-bold text-white">{reg.captainGameName || 'Unnamed Player'}</span>
                                    <div className="flex items-center gap-1.5 mt-0.5">
                                      <span className="text-xs text-primary font-semibold font-mono">UID: {reg.captainFreeFireUid || 'N/A'}</span>
                                      {reg.captainFreeFireUid && (
                                        <button
                                          onClick={() => {
                                            navigator.clipboard.writeText(reg.captainFreeFireUid);
                                            setCopiedUid(reg.id);
                                            setTimeout(() => setCopiedUid(null), 2000);
                                          }}
                                          className="p-1 text-primary hover:text-white rounded hover:bg-primary/20 transition-all cursor-pointer"
                                          title="Copy Free Fire UID"
                                        >
                                          {copiedUid === reg.id ? <CheckCircle size={12} className="text-emerald-400" /> : <Copy size={12} />}
                                        </button>
                                      )}
                                    </div>
                                  </div>
                                </td>
                                <td className="py-4 px-4 text-sm text-textSecondary">
                                  {new Date(reg.registeredAt).toLocaleDateString()}
                                </td>
                                <td className="py-4 px-4 text-center font-bold">
                                  {reg.placement ? (
                                    <span className={`px-2.5 py-0.5 rounded text-[10px] uppercase font-bold tracking-wider ${reg.placement === 1 ? 'bg-[#FFD700]/10 text-[#FFD700] border border-[#FFD700]/30' :
                                        reg.placement === 2 ? 'bg-[#C0C0C0]/10 text-[#C0C0C0] border border-[#C0C0C0]/30' :
                                          'bg-[#CD7F32]/10 text-[#CD7F32] border border-[#CD7F32]/30'
                                      }`}>
                                      Rank {reg.placement}
                                    </span>
                                  ) : '-'}
                                </td>
                                <td className="py-4 px-4 text-center text-sm text-white">
                                  {reg.kills !== null && reg.kills !== undefined ? reg.kills : 0}
                                </td>
                                <td className="py-4 px-4 text-right">
                                  <div className="flex items-center justify-end gap-2">
                                    <button
                                      onClick={() => handleViewMembers(reg)}
                                      className="p-1.5 rounded bg-card border border-borderColor/60 text-textSecondary hover:text-white hover:border-borderColor transition-all"
                                      title="View Members"
                                    >
                                      <Users size={14} />
                                    </button>
                                    <button
                                      onClick={() => handleRemoveTeam(reg.teamId, reg.teamName)}
                                      className="p-1.5 rounded bg-secondary/15 border border-secondary/30 text-secondary hover:bg-secondary/20 transition-all"
                                      title="Remove Team"
                                    >
                                      <Trash2 size={14} />
                                    </button>
                                  </div>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                      <Pagination currentPage={currentPage} totalItems={filteredRegs.length} pageSize={12} onPageChange={setAdminRegPage} />
                    </div>
                  );
                })()}
              </motion.div>
            )}
          </div>
        </div>
      ) : adminView === 'users' ? (
        <div className="flex-grow max-w-7xl mx-auto w-full px-6 py-8 flex flex-col gap-8">
          {/* Stats Bar */}
          <div className="grid grid-cols-3 gap-2 sm:gap-6">
            <div className="glass-panel p-3 sm:p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-1 sm:gap-4">
              <div className="min-w-0">
                <p className="text-textSecondary text-[10px] sm:text-xs uppercase tracking-wider mb-0.5 sm:mb-1 font-semibold truncate" title="Total Registered Users">
                  <span className="sm:hidden">Total Users</span>
                  <span className="hidden sm:inline">Total Registered Users</span>
                </p>
                <h4 className="text-lg sm:text-3xl font-display font-bold text-white">{userStats.total}</h4>
              </div>
              <div className="w-8 h-8 sm:w-12 sm:h-12 rounded-xl sm:rounded-2xl bg-primary/10 flex items-center justify-center border border-primary/20 shrink-0 self-end sm:self-auto">
                <Users className="text-primary w-4 h-4 sm:w-5 sm:h-5" />
              </div>
            </div>

            <div className="glass-panel p-3 sm:p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-1 sm:gap-4">
              <div className="min-w-0">
                <p className="text-textSecondary text-[10px] sm:text-xs uppercase tracking-wider mb-0.5 sm:mb-1 font-semibold truncate" title="Online Right Now">
                  <span className="sm:hidden">Online</span>
                  <span className="hidden sm:inline">Online Right Now</span>
                </p>
                <h4 className="text-lg sm:text-3xl font-display font-bold text-emerald-400">{userStats.online}</h4>
              </div>
              <div className="w-8 h-8 sm:w-12 sm:h-12 rounded-xl sm:rounded-2xl bg-emerald-500/10 flex items-center justify-center border border-emerald-500/20 shrink-0 self-end sm:self-auto">
                <span className="w-2.5 h-2.5 sm:w-3 sm:h-3 rounded-full bg-emerald-500 animate-pulse"></span>
              </div>
            </div>

            <div className="glass-panel p-3 sm:p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-1 sm:gap-4">
              <div className="min-w-0">
                <p className="text-textSecondary text-[10px] sm:text-xs uppercase tracking-wider mb-0.5 sm:mb-1 font-semibold truncate" title="Offline Users">
                  <span className="sm:hidden">Offline</span>
                  <span className="hidden sm:inline">Offline</span>
                </p>
                <h4 className="text-lg sm:text-3xl font-display font-bold text-textSecondary">{userStats.offline}</h4>
              </div>
              <div className="w-8 h-8 sm:w-12 sm:h-12 rounded-xl sm:rounded-2xl bg-white/5 flex items-center justify-center border border-borderColor shrink-0 self-end sm:self-auto">
                <Users className="text-textSecondary w-4 h-4 sm:w-5 sm:h-5" />
              </div>
            </div>
          </div>

          {/* User Directory Table */}
          <div className="glass-panel p-6">
            <div className="flex flex-col md:flex-row md:items-center justify-between gap-4 mb-6">
              <div className="flex items-center gap-3">
                <h3 className="text-xl font-bold font-display text-white">Registered Users</h3>
                <button
                  onClick={fetchUsers}
                  className="p-2 rounded bg-card border border-borderColor text-textSecondary hover:text-white hover:border-borderColor transition-all flex items-center gap-1.5 text-xs font-semibold cursor-pointer"
                  title="Refresh Users Directory"
                >
                  <RefreshCw size={14} className={usersLoading ? 'animate-spin' : ''} />
                  <span>Refresh</span>
                </button>
              </div>
              <div className="relative w-full md:w-72">
                <Search className="absolute left-3 top-1/2 -translate-y-1/2 text-textSecondary" size={16} />
                <input
                  type="text"
                  placeholder="Search by email, name, role..."
                  className="input-field pl-10 py-2 text-sm"
                  value={userSearchQuery}
                  onChange={e => setUserSearchQuery(e.target.value)}
                />
              </div>
            </div>

            {usersLoading ? (
              <LoadingSpinner size={40} text="Loading directory..." />
            ) : usersError ? (
              <div className="text-center py-12 bg-secondary/15 border border-secondary/30 rounded-xl">
                <p className="text-secondary text-sm">{usersError}</p>
              </div>
            ) : usersList.length === 0 ? (
              <div className="text-center py-12 bg-elevated/20 rounded-xl border border-borderColor/60">
                <p className="text-textSecondary text-sm">No users registered on the platform yet.</p>
              </div>
            ) : (() => {
              const filteredUsers = usersList.filter(u => {
                const q = userSearchQuery.toLowerCase();
                return (
                  (u.email || '').toLowerCase().includes(q) ||
                  (u.gameName || '').toLowerCase().includes(q) ||
                  (u.role || '').toLowerCase().includes(q)
                );
              });
              const { slice: pagedUsers, currentPage } = paginateItems(filteredUsers, usersPage, 12);
              return (
                <div className="space-y-3">
                  <div className="overflow-x-auto">
                    <table className="w-full text-left border-collapse">
                      <thead>
                        <tr className="border-b border-borderColor text-textSecondary text-xs uppercase tracking-wider">
                          <th className="py-3 px-4">Avatar</th>
                          <th className="py-3 px-4">Email</th>
                          <th className="py-3 px-4">Role</th>
                          <th className="py-3 px-4">In-Game Name</th>
                          <th className="py-3 px-4">Free Fire UID</th>
                          <th className="py-3 px-4">Activity Status</th>
                          <th className="py-3 px-4">Member Since</th>
                          <th className="py-3 px-4 text-right">Actions</th>
                        </tr>
                      </thead>
                      <tbody>
                        {pagedUsers.map((u) => {
                          const isOnline = u.lastActiveAt && (Date.now() - new Date(u.lastActiveAt).getTime()) < 5 * 60 * 1000;
                          const lastActiveStr = u.lastActiveAt
                            ? new Date(u.lastActiveAt).toLocaleString()
                            : 'Never';

                          const roleBadgeClass = u.role === 'ROLE_SUPER_ADMIN'
                            ? 'bg-gold/15 text-gold border-gold/40 font-bold'
                            : u.role === 'ROLE_ADMIN'
                            ? 'bg-secondary/15 text-secondary border-secondary/30'
                            : 'bg-primary/10 text-primary border-primary/20';

                          const roleLabel = u.role === 'ROLE_SUPER_ADMIN'
                            ? '👑 Super Admin'
                            : u.role === 'ROLE_ADMIN'
                            ? 'Sub-Admin'
                            : 'Player';

                          return (
                            <tr key={u.id} className="border-b border-borderColor/60 hover:bg-white/5 transition-colors text-sm">
                              <td className="py-4 px-4">
                                <div className="w-10 h-10 rounded-full overflow-hidden border border-borderColor bg-elevated/20 flex items-center justify-center">
                                  {u.avatarUrl ? (
                                    <img src={getImageUrl(u.avatarUrl)} alt="Avatar" className="w-full h-full object-cover" />
                                  ) : (
                                    <Users size={16} className="text-textSecondary" />
                                  )}
                                </div>
                              </td>
                              <td className="py-4 px-4 font-medium text-white">
                                <button
                                  onClick={() => handleViewUserProfile(u)}
                                  className="hover:text-primary transition-colors focus:outline-none text-left cursor-pointer font-medium"
                                >
                                  {u.email}
                                </button>
                              </td>
                              <td className="py-4 px-4">
                                <span className={`text-xs font-bold px-2.5 py-1 rounded border uppercase tracking-wider ${roleBadgeClass}`}>
                                  {roleLabel}
                                </span>
                              </td>
                              <td className="py-4 px-4 text-textSecondary">
                                {u.gameName ? (
                                  <button
                                    onClick={() => handleViewUserProfile(u)}
                                    className="hover:text-primary transition-colors focus:outline-none text-left cursor-pointer"
                                  >
                                    {u.gameName}
                                  </button>
                                ) : (
                                  <span className="italic text-textSecondary/40">Not Set</span>
                                )}
                              </td>
                              <td className="py-4 px-4 text-textSecondary">{u.freeFireUid || <span className="italic text-textSecondary/40">Not Set</span>}</td>
                              <td className="py-4 px-4">
                                <div className="flex items-center gap-2">
                                  <span className={`w-2.5 h-2.5 rounded-full ${isOnline ? 'bg-emerald-500 animate-pulse' : 'bg-textSecondary/30'}`}></span>
                                  <span className={isOnline ? 'text-emerald-400 font-semibold' : 'text-textSecondary text-xs'}>
                                    {isOnline ? 'Online' : `Offline (Last active: ${lastActiveStr})`}
                                  </span>
                                </div>
                              </td>
                              <td className="py-4 px-4 text-textSecondary text-xs">
                                {u.createdAt ? new Date(u.createdAt).toLocaleDateString() : 'N/A'}
                              </td>
                              <td className="py-4 px-4 text-right">
                                <div className="flex justify-end gap-2">
                                  <button
                                    onClick={() => handleViewUserProfile(u)}
                                    className="p-1.5 rounded bg-primary/10 border border-primary/20 text-primary hover:bg-primary/20 transition-all cursor-pointer"
                                    title="View User Details"
                                  >
                                    <UserIcon size={14} />
                                  </button>
                                  {isSuperAdmin && (
                                    <button
                                      onClick={() => handleOpenEditAdminModal(u)}
                                      className="p-1.5 rounded bg-indigo-500/10 border border-indigo-500/20 text-primary hover:bg-indigo-500/20 transition-all cursor-pointer"
                                      title="Configure Sub-Admin Access & Permissions"
                                    >
                                      <Shield size={14} />
                                    </button>
                                  )}
                                  {u.role !== 'ROLE_ADMIN' && (u.role !== 'ROLE_SUPER_ADMIN' || isSuperAdmin) && (
                                    <>
                                      {u.isBlocked ? (
                                        <button
                                          onClick={() => handleUnblockUser(u.id)}
                                          className="p-1.5 rounded bg-emerald-500/10 border border-emerald-500/20 text-emerald-400 hover:bg-emerald-500/20 transition-all cursor-pointer"
                                          title="Unblock User"
                                        >
                                          <CheckCircle size={14} />
                                        </button>
                                      ) : (
                                        <button
                                          onClick={() => handleBlockUser(u.id)}
                                          className="p-1.5 rounded bg-gold/15 border border-gold/30 text-gold hover:bg-gold/20 transition-all cursor-pointer"
                                          title="Block User"
                                        >
                                          <UserX size={14} />
                                        </button>
                                      )}
                                      <button
                                        onClick={() => handleDeleteUser(u.id)}
                                        className="p-1.5 rounded bg-secondary/15 border border-secondary/30 text-secondary hover:bg-secondary/20 transition-all cursor-pointer"
                                        title="Delete User"
                                      >
                                        <Trash2 size={14} />
                                      </button>
                                    </>
                                  )}
                                </div>
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>
                  <Pagination currentPage={currentPage} totalItems={filteredUsers.length} pageSize={12} onPageChange={setUsersPage} />
                </div>
              );
            })()}
          </div>
        </div>
      ) : adminView === 'support' ? (
        <div className="flex-grow max-w-7xl mx-auto w-full px-6 py-8 flex flex-col gap-8">
          {/* Support Stats Bar */}
          <div className="grid grid-cols-3 gap-2 sm:gap-6">
            <div className="glass-panel p-3 sm:p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-1 sm:gap-4">
              <div className="min-w-0">
                <p className="text-textSecondary text-[10px] sm:text-xs uppercase tracking-wider mb-0.5 sm:mb-1 font-semibold truncate" title="Total Tickets">
                  <span className="sm:hidden">Total</span>
                  <span className="hidden sm:inline">Total Tickets</span>
                </p>
                <h4 className="text-lg sm:text-3xl font-display font-bold text-white">{supportTickets.length}</h4>
              </div>
              <div className="w-8 h-8 sm:w-12 sm:h-12 rounded-xl sm:rounded-2xl bg-primary/10 flex items-center justify-center border border-primary/20 shrink-0 self-end sm:self-auto">
                <MessageSquare className="text-primary w-4 h-4 sm:w-5 sm:h-5" />
              </div>
            </div>

            <div className="glass-panel p-3 sm:p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-1 sm:gap-4">
              <div className="min-w-0">
                <p className="text-textSecondary text-[10px] sm:text-xs uppercase tracking-wider mb-0.5 sm:mb-1 font-semibold flex items-center gap-1 truncate" title="Pending Tickets">
                  <span className="sm:hidden">Pending</span>
                  <span className="hidden sm:inline">Pending Tickets</span>
                  {pendingTicketsCount > 0 && (
                    <span className="relative flex h-2 w-2 shrink-0">
                      <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
                      <span className="relative inline-flex rounded-full h-2 w-2 bg-secondary shadow-[0_0_6px_rgba(244,63,94,1)]"></span>
                    </span>
                  )}
                </p>
                <h4 className={`text-lg sm:text-3xl font-display font-bold ${pendingTicketsCount > 0 ? 'text-secondary' : 'text-gold'}`}>
                  {pendingTicketsCount}
                </h4>
              </div>
              <div className={`w-8 h-8 sm:w-12 sm:h-12 rounded-xl sm:rounded-2xl flex items-center justify-center border shrink-0 self-end sm:self-auto ${pendingTicketsCount > 0 ? 'bg-secondary/15 border-secondary/30' : 'bg-gold/15 border-gold/30'}`}>
                <Clock className={`${pendingTicketsCount > 0 ? 'text-secondary' : 'text-gold'} w-4 h-4 sm:w-5 sm:h-5`} />
              </div>
            </div>

            <div className="glass-panel p-3 sm:p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-1 sm:gap-4">
              <div className="min-w-0">
                <p className="text-textSecondary text-[10px] sm:text-xs uppercase tracking-wider mb-0.5 sm:mb-1 font-semibold truncate" title="Resolved Tickets">
                  <span className="sm:hidden">Resolved</span>
                  <span className="hidden sm:inline">Resolved Tickets</span>
                </p>
                <h4 className="text-lg sm:text-3xl font-display font-bold text-emerald-400">
                  {supportTickets.filter(t => t.status === 'Resolved').length}
                </h4>
              </div>
              <div className="w-8 h-8 sm:w-12 sm:h-12 rounded-xl sm:rounded-2xl bg-emerald-500/10 flex items-center justify-center border border-emerald-500/20 shrink-0 self-end sm:self-auto">
                <CheckCircle className="text-emerald-400 w-4 h-4 sm:w-5 sm:h-5" />
              </div>
            </div>
          </div>

          {/* Support Tickets Table */}
          <div className="glass-panel p-6">
            <div className="flex flex-col md:flex-row md:items-center justify-between gap-4 mb-6">
              <h3 className="text-xl font-bold font-display text-white">Customer Support Tickets</h3>
              <div className="flex items-center gap-4">
                <select
                  className="input-field py-2 text-sm bg-card w-36 cursor-pointer"
                  value={supportFilter}
                  onChange={e => setSupportFilter(e.target.value as any)}
                >
                  <option value="all">All Tickets</option>
                  <option value="pending">Pending</option>
                  <option value="resolved">Resolved</option>
                </select>
              </div>
            </div>

            {supportLoading ? (
              <LoadingSpinner size={40} text="Loading support tickets..." />
            ) : supportError ? (
              <div className="text-center py-12 bg-secondary/15 border border-secondary/30 rounded-xl">
                <p className="text-secondary text-sm">{supportError}</p>
              </div>
            ) : supportTickets.length === 0 ? (
              <div className="text-center py-12 bg-elevated/20 rounded-xl border border-borderColor/60">
                <p className="text-textSecondary text-sm">No support tickets found.</p>
              </div>
            ) : (() => {
              const filteredTickets = supportTickets.filter(t => {
                if (supportFilter === 'pending') return t.status === 'Pending';
                if (supportFilter === 'resolved') return t.status === 'Resolved';
                return true;
              });
              const { slice: pagedTickets, currentPage } = paginateItems(filteredTickets, supportPage, 12);
              return (
                <div className="space-y-3">
                  <div className="overflow-x-auto">
                    <table className="w-full text-left border-collapse">
                      <thead>
                        <tr className="border-b border-borderColor text-textSecondary text-xs uppercase tracking-wider">
                          <th className="py-3 px-4">User Email</th>
                          <th className="py-3 px-4">Subject</th>
                          <th className="py-3 px-4">Status</th>
                          <th className="py-3 px-4">Submitted Date</th>
                          <th className="py-3 px-4 text-right">Actions</th>
                        </tr>
                      </thead>
                      <tbody>
                        {pagedTickets.map((t) => {
                          const date = new Date(t.createdAt).toLocaleString();
                          return (
                            <tr key={t.id} className="border-b border-borderColor/60 hover:bg-white/5 transition-colors text-sm">
                              <td className="py-4 px-4 font-medium text-white">{t.user?.email || 'Unknown User'}</td>
                              <td className="py-4 px-4 text-textSecondary">{t.subject}</td>
                              <td className="py-4 px-4">
                                <span className={`text-[10px] uppercase font-bold tracking-wider px-2 py-0.5 rounded inline-flex items-center gap-1.5 ${t.status === 'Resolved'
                                    ? 'bg-emerald-500/10 text-emerald-400 border border-emerald-500/20'
                                    : 'bg-secondary/15 text-secondary border border-secondary/30'
                                  }`}>
                                  {t.status === 'Pending' && (
                                    <span className="relative flex h-1.5 w-1.5">
                                      <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
                                      <span className="relative inline-flex rounded-full h-1.5 w-1.5 bg-secondary"></span>
                                    </span>
                                  )}
                                  {t.status}
                                </span>
                              </td>
                              <td className="py-4 px-4 text-textSecondary text-xs">{date}</td>
                              <td className="py-4 px-4 text-right">
                                <button
                                  onClick={() => {
                                    setSelectedTicket(t);
                                    setReplyText(t.reply || '');
                                    setIsReplyModalOpen(true);
                                  }}
                                  className="px-3 py-1.5 rounded text-xs font-semibold bg-primary/20 hover:bg-primary/30 border border-primary/30 text-primary transition-colors cursor-pointer"
                                >
                                  {t.status === 'Resolved' ? 'View Details' : 'Reply & Resolve'}
                                </button>
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>
                  <Pagination currentPage={currentPage} totalItems={filteredTickets.length} pageSize={12} onPageChange={setSupportPage} />
                </div>
              );
            })()}
          </div>
        </div>
      ) : adminView === 'deposits' ? (
        <div className="flex-grow max-w-7xl mx-auto w-full px-6 py-8 flex flex-col gap-8">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="text-white font-display font-bold text-xl flex items-center gap-2">
                Pending Manual Deposits
                {pendingDeposits.length > 0 && (
                  <span className="relative flex h-2.5 w-2.5">
                    <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
                    <span className="relative inline-flex rounded-full h-2.5 w-2.5 bg-secondary shadow-[0_0_6px_rgba(244,63,94,1)]"></span>
                  </span>
                )}
              </h3>
              <p className="text-textSecondary text-xs mt-1">Review UTR / transaction IDs submitted by players against your bank statement</p>
            </div>
            <button
              onClick={() => fetchPendingDeposits(false)}
              className="p-2 rounded bg-card border border-borderColor/60 text-textSecondary hover:text-white hover:border-borderColor transition-all flex items-center gap-2 text-xs font-semibold cursor-pointer"
            >
              <RefreshCw size={14} className={depositsLoading ? 'animate-spin' : ''} /> Refresh List
            </button>
          </div>

          {depositsError && (
            <div className="glass-panel p-4 border border-secondary/30 bg-secondary/5 text-secondary text-sm rounded-xl flex items-center gap-2">
              <AlertCircle size={16} /> {depositsError}
            </div>
          )}

          {depositsLoading ? (
            <LoadingSpinner size={40} text="Fetching manual deposits..." />
          ) : pendingDeposits.length === 0 ? (
            <div className="glass-panel p-12 text-center text-textSecondary border border-borderColor/60 rounded-2xl flex flex-col items-center justify-center gap-3">
              <CheckCircle size={36} className="text-emerald-500/70" />
              <div>
                <p className="text-white font-bold">No pending deposits</p>
                <p className="text-xs mt-1">All manual deposit requests have been verified and processed.</p>
              </div>
            </div>
          ) : (
            <div className="glass-panel border border-borderColor/60 rounded-2xl overflow-hidden shadow-2xl bg-elevated/10">
              <div className="overflow-x-auto">
                <table className="w-full text-left border-collapse">
                  <thead>
                    <tr className="border-b border-borderColor text-textSecondary text-xs uppercase tracking-wider bg-elevated/30">
                      <th className="py-3 px-4">Player Email</th>
                      <th className="py-3 px-4">In-Game Name</th>
                      <th className="py-3 px-4">Amount</th>
                      <th className="py-3 px-4">Submitted UTR / Ref No</th>
                      <th className="py-3 px-4">Submitted Date</th>
                      <th className="py-3 px-4 text-right">Verification Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {paginateItems(pendingDeposits, depositsPage, 12).slice.map((deposit) => {
                      const date = new Date(deposit.createdAt).toLocaleString();
                      return (
                        <tr key={deposit.id} className="border-b border-borderColor/60 hover:bg-white/5 transition-colors text-sm">
                          <td className="py-4 px-4 font-semibold text-white">
                            <div className="flex items-center gap-2">
                              <span className="relative flex h-2 w-2 flex-shrink-0">
                                <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
                                <span className="relative inline-flex rounded-full h-2 w-2 bg-secondary shadow-[0_0_6px_rgba(244,63,94,1)]"></span>
                              </span>
                              <span>{deposit.userEmail}</span>
                            </div>
                          </td>
                          <td className="py-4 px-4 text-textSecondary">{deposit.username || 'N/A'}</td>
                          <td className="py-4 px-4 font-display font-bold text-emerald-400">₹{deposit.amount.toFixed(2)}</td>
                          <td className="py-4 px-4 font-mono font-bold text-white tracking-wider">
                            <div className="flex items-center gap-2">
                              <span>{deposit.paymentReference}</span>
                              {deposit.paymentReference && (
                                <button
                                  onClick={() => {
                                    navigator.clipboard.writeText(deposit.paymentReference);
                                    setCopiedTxId(deposit.id);
                                    setTimeout(() => setCopiedTxId(null), 2000);
                                  }}
                                  className="p-1 text-primary hover:text-white rounded hover:bg-primary/20 transition-all cursor-pointer"
                                  title="Copy UTR Reference"
                                >
                                  {copiedTxId === deposit.id ? <CheckCircle size={14} className="text-emerald-400" /> : <Copy size={14} />}
                                </button>
                              )}
                            </div>
                          </td>
                          <td className="py-4 px-4 text-textSecondary text-xs">{date}</td>
                          <td className="py-4 px-4 text-right">
                            <div className="flex items-center justify-end gap-2">
                              <button
                                onClick={() => handleVerifyDeposit(deposit.id, true)}
                                disabled={actionLoading}
                                className="px-3 py-1.5 rounded text-xs font-bold bg-emerald-500/10 border border-emerald-500/20 text-emerald-400 hover:bg-emerald-500/20 transition-all cursor-pointer disabled:opacity-50"
                              >
                                Approve
                              </button>
                              <button
                                onClick={() => handleVerifyDeposit(deposit.id, false)}
                                disabled={actionLoading}
                                className="px-3 py-1.5 rounded text-xs font-bold bg-secondary/15 border border-secondary/30 text-secondary hover:bg-secondary/20 transition-all cursor-pointer disabled:opacity-50"
                              >
                                Reject
                              </button>
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
              {pendingDeposits.length > 12 && (
                <div className="px-4 pb-4">
                  <Pagination
                    currentPage={paginateItems(pendingDeposits, depositsPage, 12).currentPage}
                    totalItems={pendingDeposits.length}
                    pageSize={12}
                    onPageChange={setDepositsPage}
                  />
                </div>
              )}
            </div>
          )}
        </div>
      ) : adminView === 'withdrawals' ? (
        <div className="flex-grow max-w-7xl mx-auto w-full px-6 py-8 flex flex-col gap-8">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="text-white font-display font-bold text-xl flex items-center gap-2">
                Pending Manual Withdrawals
                {pendingWithdrawals.length > 0 && (
                  <span className="relative flex h-2.5 w-2.5">
                    <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
                    <span className="relative inline-flex rounded-full h-2.5 w-2.5 bg-secondary shadow-[0_0_6px_rgba(244,63,94,1)]"></span>
                  </span>
                )}
              </h3>
              <p className="text-textSecondary text-xs mt-1">Review withdrawal requests, check UPI / Bank details, make payouts, and verify status.</p>
            </div>
            <button
              onClick={() => fetchPendingWithdrawals(false)}
              className="p-2 rounded bg-card border border-borderColor/60 text-textSecondary hover:text-white hover:border-borderColor transition-all flex items-center gap-2 text-xs font-semibold cursor-pointer"
            >
              <RefreshCw size={14} className={withdrawalsLoading ? 'animate-spin' : ''} /> Refresh List
            </button>
          </div>

          {withdrawalsError && (
            <div className="glass-panel p-4 border border-secondary/30 bg-secondary/5 text-secondary text-sm rounded-xl flex items-center gap-2">
              <AlertCircle size={16} /> {withdrawalsError}
            </div>
          )}

          {withdrawalsLoading ? (
            <LoadingSpinner size={40} text="Fetching manual withdrawals..." />
          ) : pendingWithdrawals.length === 0 ? (
            <div className="glass-panel p-12 text-center text-textSecondary border border-borderColor/60 rounded-2xl flex flex-col items-center justify-center gap-3">
              <CheckCircle size={36} className="text-emerald-500/70" />
              <div>
                <p className="text-white font-bold">No pending withdrawals</p>
                <p className="text-xs mt-1">All withdrawal requests have been verified and processed.</p>
              </div>
            </div>
          ) : (
            <div className="glass-panel border border-borderColor/60 rounded-2xl overflow-hidden shadow-2xl bg-elevated/10">
              <div className="overflow-x-auto">
                <table className="w-full text-left border-collapse">
                  <thead>
                    <tr className="border-b border-borderColor text-textSecondary text-xs uppercase tracking-wider bg-elevated/30">
                      <th className="py-3 px-4">Player Email</th>
                      <th className="py-3 px-4">In-Game Name</th>
                      <th className="py-3 px-4">Amount</th>
                      <th className="py-3 px-4">Payout Details</th>
                      <th className="py-3 px-4">Requested Date</th>
                      <th className="py-3 px-4 text-right">Verification Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {paginateItems(pendingWithdrawals, withdrawalsPage, 12).slice.map((withdrawal) => {
                      const date = new Date(withdrawal.createdAt).toLocaleString();
                      return (
                        <tr key={withdrawal.id} className="border-b border-borderColor/60 hover:bg-white/5 transition-colors text-sm">
                          <td className="py-4 px-4 font-semibold text-white">
                            <div className="flex items-center gap-2">
                              <span className="relative flex h-2 w-2 flex-shrink-0">
                                <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
                                <span className="relative inline-flex rounded-full h-2 w-2 bg-secondary shadow-[0_0_6px_rgba(244,63,94,1)]"></span>
                              </span>
                              <span>{withdrawal.userEmail}</span>
                            </div>
                          </td>
                          <td className="py-4 px-4 text-textSecondary">{withdrawal.username || 'N/A'}</td>
                          <td className="py-4 px-4 font-display font-bold text-secondary">₹{withdrawal.amount.toFixed(2)}</td>
                          <td className="py-4 px-4 text-white font-medium">
                            {(() => {
                              const desc = withdrawal.description || '';
                              const upiMatch = desc.match(/UPI:\s*([^\s|]+)/i);
                              const accMatch = desc.match(/Bank A\/C:\s*([^|]+)/i);
                              const holderMatch = desc.match(/Holder:\s*([^|]+)/i);
                              const ifscMatch = desc.match(/IFSC:\s*([^|]+)/i);

                              if (upiMatch) {
                                const upiId = upiMatch[1].trim();
                                return (
                                  <div className="flex items-center gap-2">
                                    <span className="text-xs text-textSecondary uppercase font-bold">UPI ID:</span>
                                    <span className="font-mono text-sm font-bold text-white bg-card px-2.5 py-1 rounded border border-borderColor">{upiId}</span>
                                    <button
                                      onClick={() => {
                                        navigator.clipboard.writeText(upiId);
                                        setCopiedTxId(withdrawal.id + '_upi');
                                        setTimeout(() => setCopiedTxId(null), 2000);
                                      }}
                                      className="p-1.5 text-primary hover:text-white rounded bg-primary/10 hover:bg-primary/20 transition-all cursor-pointer flex items-center gap-1 text-xs font-semibold"
                                      title="Copy UPI ID"
                                    >
                                      {copiedTxId === (withdrawal.id + '_upi') ? <><CheckCircle size={14} className="text-emerald-400" /> Copied UPI</> : <><Copy size={14} /> Copy UPI ID</>}
                                    </button>
                                  </div>
                                );
                              }

                              if (accMatch || holderMatch || ifscMatch) {
                                const accNo = accMatch ? accMatch[1].trim() : '';
                                const holder = holderMatch ? holderMatch[1].trim() : '';
                                const ifsc = ifscMatch ? ifscMatch[1].trim() : '';

                                return (
                                  <div className="flex flex-col gap-1.5 py-1">
                                    {accNo && (
                                      <div className="flex items-center gap-2 text-xs">
                                        <span className="text-textSecondary font-semibold uppercase text-[10px] w-16">A/C No:</span>
                                        <span className="font-mono text-white font-bold">{accNo}</span>
                                        <button
                                          onClick={() => {
                                            navigator.clipboard.writeText(accNo);
                                            setCopiedTxId(withdrawal.id + '_acc');
                                            setTimeout(() => setCopiedTxId(null), 2000);
                                          }}
                                          className="p-1 text-primary hover:text-white rounded hover:bg-primary/20 transition-all cursor-pointer"
                                          title="Copy Account Number"
                                        >
                                          {copiedTxId === (withdrawal.id + '_acc') ? <CheckCircle size={12} className="text-emerald-400" /> : <Copy size={12} />}
                                        </button>
                                      </div>
                                    )}
                                    {holder && (
                                      <div className="flex items-center gap-2 text-xs">
                                        <span className="text-textSecondary font-semibold uppercase text-[10px] w-16">Holder:</span>
                                        <span className="text-white font-semibold">{holder}</span>
                                        <button
                                          onClick={() => {
                                            navigator.clipboard.writeText(holder);
                                            setCopiedTxId(withdrawal.id + '_holder');
                                            setTimeout(() => setCopiedTxId(null), 2000);
                                          }}
                                          className="p-1 text-primary hover:text-white rounded hover:bg-primary/20 transition-all cursor-pointer"
                                          title="Copy Account Holder Name"
                                        >
                                          {copiedTxId === (withdrawal.id + '_holder') ? <CheckCircle size={12} className="text-emerald-400" /> : <Copy size={12} />}
                                        </button>
                                      </div>
                                    )}
                                    {ifsc && (
                                      <div className="flex items-center gap-2 text-xs">
                                        <span className="text-textSecondary font-semibold uppercase text-[10px] w-16">IFSC:</span>
                                        <span className="font-mono text-gold font-bold">{ifsc}</span>
                                        <button
                                          onClick={() => {
                                            navigator.clipboard.writeText(ifsc);
                                            setCopiedTxId(withdrawal.id + '_ifsc');
                                            setTimeout(() => setCopiedTxId(null), 2000);
                                          }}
                                          className="p-1 text-primary hover:text-white rounded hover:bg-primary/20 transition-all cursor-pointer"
                                          title="Copy IFSC Code"
                                        >
                                          {copiedTxId === (withdrawal.id + '_ifsc') ? <CheckCircle size={12} className="text-emerald-400" /> : <Copy size={12} />}
                                        </button>
                                      </div>
                                    )}
                                  </div>
                                );
                              }

                              return (
                                <div className="flex items-center gap-2">
                                  <span className="font-mono text-sm">{desc}</span>
                                  {desc && (
                                    <button
                                      onClick={() => {
                                        navigator.clipboard.writeText(desc);
                                        setCopiedTxId(withdrawal.id);
                                        setTimeout(() => setCopiedTxId(null), 2000);
                                      }}
                                      className="p-1 text-primary hover:text-white rounded hover:bg-primary/20 transition-all cursor-pointer"
                                      title="Copy Payout Details"
                                    >
                                      {copiedTxId === withdrawal.id ? <CheckCircle size={14} className="text-emerald-400" /> : <Copy size={14} />}
                                    </button>
                                  )}
                                </div>
                              );
                            })()}
                          </td>
                          <td className="py-4 px-4 text-textSecondary text-xs">{date}</td>
                          <td className="py-4 px-4 text-right">
                            <div className="flex items-center justify-end gap-2">
                              <button
                                onClick={() => handleVerifyWithdrawal(withdrawal.id, true)}
                                disabled={actionLoading}
                                className="px-3 py-1.5 rounded text-xs font-bold bg-emerald-500/10 border border-emerald-500/20 text-emerald-400 hover:bg-emerald-500/20 transition-all cursor-pointer disabled:opacity-50"
                              >
                                Approve
                              </button>
                              <button
                                onClick={() => handleVerifyWithdrawal(withdrawal.id, false)}
                                disabled={actionLoading}
                                className="px-3 py-1.5 rounded text-xs font-bold bg-secondary/15 border border-secondary/30 text-secondary hover:bg-secondary/20 transition-all cursor-pointer disabled:opacity-50"
                              >
                                Reject
                              </button>
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
              {pendingWithdrawals.length > 12 && (
                <div className="px-4 pb-4">
                  <Pagination
                    currentPage={paginateItems(pendingWithdrawals, withdrawalsPage, 12).currentPage}
                    totalItems={pendingWithdrawals.length}
                    pageSize={12}
                    onPageChange={setWithdrawalsPage}
                  />
                </div>
              )}
            </div>
          )}
        </div>
      ) : adminView === 'game-verifications' ? (
        <div className="flex-grow max-w-7xl mx-auto w-full px-6 py-8 flex flex-col gap-6">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="text-2xl font-bold font-display text-white flex items-center gap-2">
                In-Game Credentials Verifications
                {gameVerifications.length > 0 && (
                  <span className="relative flex h-2.5 w-2.5">
                    <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
                    <span className="relative inline-flex rounded-full h-2.5 w-2.5 bg-secondary shadow-[0_0_6px_rgba(244,63,94,1)]"></span>
                  </span>
                )}
              </h3>
              <p className="text-textSecondary text-xs mt-1">Review and verify user In-Game Name, Free Fire UID, and Level before unlocking tournament eligibility</p>
            </div>
            <button
              onClick={() => fetchGameVerifications(false)}
              className="px-3 py-1.5 rounded text-xs font-semibold bg-card border border-borderColor text-textSecondary hover:text-white transition-all cursor-pointer flex items-center gap-2"
            >
              <RefreshCw size={14} className={gameVerificationsLoading ? 'animate-spin' : ''} /> Refresh List
            </button>
          </div>

          {gameVerificationsError && (
            <div className="glass-panel p-4 border border-secondary/30 bg-secondary/5 text-secondary text-sm rounded-xl flex items-center gap-2">
              <AlertCircle size={16} /> {gameVerificationsError}
            </div>
          )}

          {gameVerificationsLoading ? (
            <LoadingSpinner size={40} text="Fetching pending verification requests..." />
          ) : gameVerifications.length === 0 ? (
            <div className="glass-panel p-12 text-center text-textSecondary border border-borderColor/60 rounded-2xl flex flex-col items-center justify-center gap-3">
              <CheckCircle size={36} className="text-emerald-500/70" />
              <div>
                <p className="text-white font-bold">No pending verification requests</p>
                <p className="text-xs mt-1">All user in-game credential requests have been processed.</p>
              </div>
            </div>
          ) : (() => {
            const { slice: pagedVerifs, currentPage } = paginateItems(gameVerifications, gameVerifPage, 8);
            return (
              <div className="space-y-4">
                <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                  {pagedVerifs.map((req) => (
                    <div key={req.id} className="glass-panel p-6 border border-gold/30 bg-card/50 rounded-2xl flex flex-col justify-between gap-4">
                      <div>
                        <div className="flex items-center justify-between border-b border-borderColor pb-3 mb-3">
                          <div className="flex items-center gap-2">
                            <UserIcon size={18} className="text-gold" />
                            <span className="font-bold text-white text-sm">{req.userEmail}</span>
                          </div>
                          <span className="text-[10px] font-extrabold uppercase bg-secondary/15 border border-secondary/30 text-secondary px-2 py-0.5 rounded flex items-center gap-1.5">
                            <span className="relative flex h-1.5 w-1.5">
                              <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
                              <span className="relative inline-flex rounded-full h-1.5 w-1.5 bg-secondary"></span>
                            </span>
                            PENDING REVIEW
                          </span>
                        </div>

                        <div className="grid grid-cols-2 gap-3 text-xs">
                          <div className="bg-background/50 p-3 rounded-lg border border-borderColor/60">
                            <p className="text-textSecondary font-semibold uppercase text-[10px] mb-1">Requested In-Game Name</p>
                            <p className="font-bold text-white text-sm">{req.requestedGameName || 'Not Provided'}</p>
                            {req.currentGameName && (
                              <p className="text-[11px] text-textSecondary mt-1">Old: {req.currentGameName}</p>
                            )}
                          </div>

                          <div className="bg-background/50 p-3 rounded-lg border border-borderColor/60">
                            <p className="text-textSecondary font-semibold uppercase text-[10px] mb-1">Requested Free Fire UID</p>
                            <p className="font-mono font-bold text-gold text-sm">{req.requestedFreeFireUid || 'Not Provided'}</p>
                            {req.currentFreeFireUid && (
                              <p className="text-[11px] text-textSecondary mt-1">Old: {req.currentFreeFireUid}</p>
                            )}
                          </div>

                          <div className="col-span-2 bg-background/50 p-3 rounded-lg border border-borderColor/60 flex items-center justify-between">
                            <div>
                              <p className="text-textSecondary font-semibold uppercase text-[10px]">Requested Game Level</p>
                              <p className="font-bold text-emerald-400 text-sm">Level {req.requestedGameLevel || 1}</p>
                            </div>
                            <span className="text-[11px] text-textSecondary">
                              Submitted: {new Date(req.createdAt).toLocaleDateString()} {new Date(req.createdAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}
                            </span>
                          </div>
                        </div>
                      </div>

                      <div className="flex items-center justify-end gap-3 border-t border-borderColor pt-4">
                        <button
                          onClick={() => {
                            setSelectedReqForReject(req);
                            setRejectionReasonInput('');
                            setRejectModalOpen(true);
                          }}
                          disabled={actionLoading}
                          className="px-4 py-2 rounded-lg text-xs font-bold bg-secondary/15 border border-secondary/30 text-secondary hover:bg-secondary/20 transition-all cursor-pointer disabled:opacity-50"
                        >
                          Reject Request
                        </button>

                        <button
                          onClick={() => handleApproveGameVerification(req.id)}
                          disabled={actionLoading}
                          className="px-4 py-2 rounded-lg text-xs font-bold bg-emerald-500/10 border border-emerald-500/30 text-emerald-400 hover:bg-emerald-500/20 transition-all cursor-pointer disabled:opacity-50 flex items-center gap-1.5"
                        >
                          <CheckCircle size={14} /> Approve Credentials
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
                <Pagination currentPage={currentPage} totalItems={gameVerifications.length} pageSize={8} onPageChange={setGameVerifPage} />
              </div>
            );
          })()}
        </div>
      ) : adminView === 'payment-settings' ? (
        <div className="flex-grow max-w-4xl mx-auto w-full px-6 py-8 flex flex-col gap-8">
          <div className="glass-panel p-8 relative overflow-hidden border border-gold/30 shadow-2xl">
            <div className="flex items-center gap-3 mb-6 border-b border-borderColor pb-4">
              <QrCode size={28} className="text-gold" />
              <div>
                <h3 className="text-2xl font-bold font-display text-white">Payment UPI QR & Merchant Configuration</h3>
                <p className="text-textSecondary text-xs">Super Admin Tool: Update platform UPI ID and custom deposit QR code image</p>
              </div>
            </div>

            {paymentMsg && (
              <div className={`mb-6 p-4 rounded-lg text-sm border font-medium ${paymentMsg.includes('successfully') ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-400' : 'bg-secondary/15 border-secondary/30 text-secondary'}`}>
                {paymentMsg}
              </div>
            )}

            <form onSubmit={handleSavePaymentSettings} className="space-y-6">
              <div className="grid grid-cols-1 md:grid-cols-2 gap-8 items-center">
                {/* QR Code Preview */}
                <div className="text-center p-6 bg-background rounded-2xl border border-borderColor">
                  <span className="block text-xs font-semibold uppercase tracking-wider text-textSecondary mb-3">Active Deposit QR Code Preview</span>
                  <div className="bg-white p-4 rounded-xl inline-block shadow-2xl border border-borderColor mb-3">
                    <img 
                      src={newQrFile ? URL.createObjectURL(newQrFile) : (paymentSettings.upiQrUrl ? getImageUrl(paymentSettings.upiQrUrl) : qrImageDefault)} 
                      alt="UPI QR Code Preview" 
                      className="w-44 h-44 object-contain mx-auto" 
                    />
                  </div>
                  <span className="block text-[11px] text-textSecondary">
                    {newQrFile ? `Selected file: ${newQrFile.name}` : (paymentSettings.upiQrUrl ? 'Custom QR Code Active' : 'Default Platform QR Code Active')}
                  </span>
                </div>

                {/* Controls */}
                <div className="space-y-5">
                  <div>
                    <label className="block text-textSecondary text-xs font-semibold mb-2 uppercase tracking-wider">Merchant UPI ID *</label>
                    <input 
                      type="text"
                      required
                      value={newUpiId}
                      onChange={e => setNewUpiId(e.target.value)}
                      placeholder="e.g. yourname@okaxis"
                      className="w-full input-field font-medium text-white text-base py-3"
                    />
                    <span className="block text-[11px] text-textSecondary mt-1">Users will see and copy this exact UPI ID on the wallet deposit modal.</span>
                  </div>

                  <div>
                    <label className="block text-textSecondary text-xs font-semibold mb-2 uppercase tracking-wider">Upload New QR Code Image (Optional)</label>
                    <input 
                      type="file"
                      accept="image/*"
                      onChange={async e => {
                        if (e.target.files && e.target.files[0]) {
                          const compressed = await compressImageFile(e.target.files[0], 600, 0.85);
                          setNewQrFile(compressed);
                        }
                      }}
                      className="w-full text-xs text-textSecondary file:mr-4 file:py-2.5 file:px-4 file:rounded-lg file:border-0 file:text-xs file:font-semibold file:bg-primary file:text-black hover:file:bg-primary-hover file:cursor-pointer cursor-pointer"
                    />
                    <span className="block text-[11px] text-textSecondary mt-1">Upload JPEG/PNG image of your payment UPI QR code.</span>
                  </div>

                  <button
                    type="submit"
                    disabled={savingPayment}
                    className="w-full btn-primary py-3.5 flex items-center justify-center gap-2 font-bold text-sm cursor-pointer disabled:opacity-50"
                  >
                    {savingPayment ? 'Saving Configuration...' : 'Save Payment Configuration'}
                  </button>
                </div>
              </div>
            </form>
          </div>
        </div>
      ) : (
        <div className="flex-grow max-w-7xl mx-auto w-full px-6 py-8 flex flex-col gap-8">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
            <div>
              <h3 className="text-white font-display font-bold text-xl">Sub-Admin & Access Permissions Directory</h3>
              <p className="text-textSecondary text-xs mt-1">Super Admin Control: Assign role levels (Super Admin / Sub-Admin / Player) and configure granular module accesses.</p>
            </div>
            <div className="flex items-center gap-3">
              <button
                onClick={async () => {
                  await fetchUsers();
                  setIsPromoteUserModalOpen(true);
                }}
                className="btn-primary text-xs py-2 px-4 flex items-center gap-2 cursor-pointer font-bold"
              >
                <Plus size={14} /> Promote Player to Sub-Admin
              </button>
              <button
                onClick={fetchAdmins}
                className="bg-elevated hover:bg-white/10 text-white px-4 py-2 rounded-lg border border-borderColor text-xs font-bold transition-all flex items-center gap-2 cursor-pointer"
              >
                <RefreshCw size={14} /> Refresh List
              </button>
            </div>
          </div>

          {loadingAdmins ? (
            <div className="flex justify-center py-16"><Loader className="animate-spin text-gold" size={32} /></div>
          ) : (
            <div className="glass-panel border border-borderColor/60 rounded-2xl overflow-hidden shadow-2xl bg-elevated/10">
              <div className="overflow-x-auto">
                <table className="w-full text-left border-collapse">
                  <thead>
                    <tr className="border-b border-borderColor text-textSecondary text-xs uppercase tracking-wider bg-elevated/30">
                      <th className="py-3 px-4">Admin Email</th>
                      <th className="py-3 px-4">In-Game Name</th>
                      <th className="py-3 px-4">Role Tier</th>
                      <th className="py-3 px-4">Assigned Permissions</th>
                      <th className="py-3 px-4 text-right">Access Management</th>
                    </tr>
                  </thead>
                  <tbody>
                    {adminsList.map((adm) => (
                      <tr key={adm.id} className="border-b border-borderColor/60 hover:bg-white/5 transition-colors text-sm">
                        <td className="py-4 px-4 font-semibold text-white">{adm.email}</td>
                        <td className="py-4 px-4 text-textSecondary">{adm.gameName || 'N/A'}</td>
                        <td className="py-4 px-4">
                          {adm.role === 'ROLE_SUPER_ADMIN' ? (
                            <span className="bg-gradient-to-r from-amber-500 to-yellow-400 text-black font-extrabold text-[10px] px-2.5 py-1 rounded uppercase tracking-wider">
                              Super Admin
                            </span>
                          ) : (
                            <span className="bg-primary/30 border border-indigo-500/40 text-indigo-300 font-bold text-[10px] px-2.5 py-1 rounded uppercase tracking-wider">
                              Sub-Admin
                            </span>
                          )}
                        </td>
                        <td className="py-4 px-4 text-xs text-textSecondary">
                          {adm.role === 'ROLE_SUPER_ADMIN' ? (
                            <span className="text-gold font-semibold">Full Access (All System Controls)</span>
                          ) : (
                            <div className="flex flex-wrap gap-1">
                              {adm.permissions ? (
                                adm.permissions.split(',').map((p: string) => (
                                  <span key={p} className="bg-white/10 text-white px-2 py-0.5 rounded text-[10px] font-mono">
                                    {p.replace('MANAGE_', '')}
                                  </span>
                                ))
                              ) : (
                                <span className="text-emerald-400 font-semibold">Default (All Admin Modules)</span>
                              )}
                            </div>
                          )}
                        </td>
                        <td className="py-4 px-4 text-right">
                          <button
                            onClick={() => handleOpenEditAdminModal(adm)}
                            className="px-3 py-1.5 rounded text-xs font-bold bg-gold/15 border border-gold/30 text-gold hover:bg-gold/20 transition-all cursor-pointer flex items-center gap-1.5 ml-auto"
                          >
                            <Edit3 size={12} /> Configure Access & Role
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}
        </div>
      )}
      {/* Modals */}

      {/* Edit Admin Access Modal */}
      {selectedAdminUser && (
        <div className="fixed inset-0 bg-black/85 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <motion.div initial={{ opacity: 0, scale: 0.95 }} animate={{ opacity: 1, scale: 1 }} className="glass-panel max-w-lg w-full p-6 relative border border-gold/30 shadow-2xl">
            <button 
              onClick={() => setSelectedAdminUser(null)} 
              className="absolute top-4 right-4 text-textSecondary hover:text-white cursor-pointer"
            >
              <X size={20} />
            </button>
            <h3 className="text-xl font-bold font-display text-white mb-1">Configure Sub-Admin Access</h3>
            <p className="text-textSecondary text-xs mb-6">User: <strong className="text-white">{selectedAdminUser.email}</strong></p>

            <div className="space-y-5">
              <div>
                <label className="block text-textSecondary text-xs font-semibold mb-2 uppercase tracking-wider">Select Admin Role Level</label>
                <select
                  value={editRole}
                  onChange={e => setEditRole(e.target.value as any)}
                  className="w-full input-field py-2.5 text-sm bg-card font-semibold text-white"
                >
                  <option value="ROLE_ADMIN">Sub-Admin (Granted Required Accesses)</option>
                  <option value="ROLE_SUPER_ADMIN">Super Admin (Primary Developer Admin - Full Controls)</option>
                  <option value="ROLE_PLAYER">Standard Player (Revoke Admin Rights)</option>
                </select>
              </div>

              {editRole === 'ROLE_ADMIN' && (
                <div>
                  <label className="block text-textSecondary text-xs font-semibold mb-3 uppercase tracking-wider">Select Module Permissions</label>
                  <div className="space-y-2 bg-background p-4 rounded-xl border border-borderColor">
                    {[
                      { key: 'MANAGE_TOURNAMENTS', label: 'Tournaments Management (Create, Reschedule, Bracket Results)' },
                      { key: 'MANAGE_DEPOSITS', label: 'Pending Deposits Approval (Verify UTR & Credit Cash)' },
                      { key: 'MANAGE_WITHDRAWALS', label: 'Pending Withdrawals Approval (Payout Verification)' },
                      { key: 'MANAGE_GAME_VERIFICATIONS', label: 'Game Profile Verifications (Verify Free Fire UID, In-Game Name & Level)' },
                      { key: 'MANAGE_USERS', label: 'User Directory & Moderation (Block, Delete, View Profile)' },
                      { key: 'MANAGE_SUPPORT', label: 'Customer Support Tickets (View & Reply Complaints)' }
                    ].map(perm => (
                      <label key={perm.key} className="flex items-center gap-3 p-2 rounded hover:bg-white/5 cursor-pointer text-xs text-white">
                        <input
                          type="checkbox"
                          checked={editPermissions.includes(perm.key)}
                          onChange={() => togglePermission(perm.key)}
                          className="w-4 h-4 rounded text-primary focus:ring-primary bg-card border-borderColor cursor-pointer"
                        />
                        <span className="font-medium">{perm.label}</span>
                      </label>
                    ))}
                  </div>
                </div>
              )}

              <div className="flex gap-3 pt-2">
                <button
                  type="button"
                  onClick={() => setSelectedAdminUser(null)}
                  className="flex-1 py-3 bg-elevated hover:bg-white/10 text-white font-semibold rounded-md border border-borderColor transition-colors text-xs cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="button"
                  onClick={handleSaveAdminRoleAndPermissions}
                  disabled={savingAdminRole}
                  className="flex-1 btn-primary py-3 font-semibold text-xs cursor-pointer disabled:opacity-50"
                >
                  {savingAdminRole ? 'Saving...' : 'Save Admin Permissions'}
                </button>
              </div>
            </div>
          </motion.div>
        </div>
      )}

      {/* Promote Player Picker Modal */}
      {isPromoteUserModalOpen && (
        <div className="fixed inset-0 bg-black/80 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <motion.div initial={{ opacity: 0, scale: 0.95 }} animate={{ opacity: 1, scale: 1 }} className="glass-panel max-w-lg w-full p-6 relative">
            <button
              onClick={() => setIsPromoteUserModalOpen(false)}
              className="absolute top-4 right-4 text-textSecondary hover:text-white cursor-pointer"
            >
              <X size={20} />
            </button>
            <h3 className="text-xl font-bold font-display text-white mb-1">Select Player to Promote</h3>
            <p className="text-textSecondary text-xs mb-4">Choose a registered user to convert into Sub-Admin with custom module accesses.</p>

            <div className="relative mb-4">
              <Search className="absolute left-3 top-1/2 -translate-y-1/2 text-textSecondary" size={16} />
              <input
                type="text"
                placeholder="Search user by email or name..."
                className="input-field pl-10 py-2 text-sm bg-card"
                value={promoteSearchQuery}
                onChange={e => setPromoteSearchQuery(e.target.value)}
              />
            </div>

            <div className="max-h-64 overflow-y-auto space-y-2 custom-scrollbar pr-2 mb-4">
              {usersList
                .filter(u => {
                  if (!promoteSearchQuery.trim()) return true;
                  const q = promoteSearchQuery.toLowerCase();
                  return u.email.toLowerCase().includes(q) || (u.gameName && u.gameName.toLowerCase().includes(q));
                })
                .map(u => (
                  <div
                    key={u.id}
                    onClick={() => {
                      setIsPromoteUserModalOpen(false);
                      handleOpenEditAdminModal(u);
                    }}
                    className="flex items-center justify-between p-3 rounded-lg bg-card border border-borderColor/60 hover:border-primary/50 hover:bg-white/5 cursor-pointer transition-all"
                  >
                    <div className="flex items-center gap-3">
                      <div className="w-8 h-8 rounded-full bg-elevated border border-borderColor flex items-center justify-center overflow-hidden">
                        {u.avatarUrl ? <img src={getImageUrl(u.avatarUrl)} alt="Avatar" className="w-full h-full object-cover" /> : <UserIcon size={14} className="text-textSecondary" />}
                      </div>
                      <div>
                        <span className="text-sm font-bold text-white block">{u.email}</span>
                        <span className="text-xs text-textSecondary">{u.gameName || 'No Game Name'} | UID: {u.freeFireUid || 'N/A'}</span>
                      </div>
                    </div>
                    <span className={`text-[10px] uppercase font-bold px-2 py-0.5 rounded border ${u.role === 'ROLE_ADMIN' ? 'bg-indigo-500/10 text-primary border-indigo-500/20' : u.role === 'ROLE_SUPER_ADMIN' ? 'bg-gold/15 text-gold border-gold/30' : 'bg-elevated text-textSecondary border-borderColor'}`}>
                      {u.role === 'ROLE_ADMIN' ? 'Sub-Admin' : u.role === 'ROLE_SUPER_ADMIN' ? 'Super Admin' : 'Player'}
                    </span>
                  </div>
                ))}
            </div>
          </motion.div>
        </div>
      )}

      {/* Reschedule Modal */}
      {rescheduleModalOpen && (
        <div className="fixed inset-0 bg-black/80 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <motion.div initial={{ opacity: 0, scale: 0.95 }} animate={{ opacity: 1, scale: 1 }} className="glass-panel max-w-sm w-full p-6 relative">
            <button onClick={() => setRescheduleModalOpen(false)} className="absolute top-4 right-4 text-textSecondary hover:text-white"><X size={20} /></button>
            <h3 className="text-xl font-bold text-white mb-2">Reschedule Tournament</h3>
            <p className="text-textSecondary text-sm mb-4">Set a new date and time for <span className="text-white">{selectedTournament?.name}</span>.</p>

            <input
              type="datetime-local"
              className="input-field w-full mb-4 bg-card"
              value={newMatchTiming}
              onChange={e => setNewMatchTiming(e.target.value)}
            />

            <button onClick={handleReschedule} disabled={!newMatchTiming || actionLoading} className="btn-primary w-full py-2">
              {actionLoading ? 'Updating...' : 'Confirm Reschedule'}
            </button>
          </motion.div>
        </div>
      )}

      {/* Members Modal */}
      {membersModalOpen && selectedTeam && (
        <div className="fixed inset-0 bg-black/80 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <motion.div initial={{ opacity: 0, scale: 0.95 }} animate={{ opacity: 1, scale: 1 }} className="glass-panel max-w-md w-full p-6 relative">
            <button onClick={() => setMembersModalOpen(false)} className="absolute top-4 right-4 text-textSecondary hover:text-white"><X size={20} /></button>
            <h3 className="text-xl font-bold text-white mb-2">Team Members</h3>
            <p className="text-textSecondary text-sm mb-6">Roster for <span className="text-white font-bold">{selectedTeam.teamName}</span></p>

            {loadingMembers ? (
              <div className="flex justify-center py-8"><Loader className="animate-spin text-primary" size={24} /></div>
            ) : (
              <div className="space-y-2">
                {teamMembers.map((member: any) => (
                  <div key={member.userId} className="flex justify-between items-center bg-card border border-borderColor/60 p-3 rounded-lg">
                    <div className="flex items-center gap-3">
                      <div className="w-8 h-8 rounded-full bg-background flex items-center justify-center border border-borderColor overflow-hidden">
                        {member.avatarUrl ? <img src={getImageUrl(member.avatarUrl)} alt="Avatar" className="w-full h-full object-cover" /> : <UserX size={14} className="text-textSecondary" />}
                      </div>
                      <div>
                        <div className="text-sm font-bold text-white">{member.gameName}</div>
                        <div className="flex items-center gap-1.5 text-xs text-textSecondary font-mono mt-0.5">
                          <span>UID: {member.freeFireUid || 'N/A'}</span>
                          {member.freeFireUid && (
                            <button
                              onClick={() => {
                                navigator.clipboard.writeText(member.freeFireUid);
                                setCopiedUid(member.userId);
                                setTimeout(() => setCopiedUid(null), 2000);
                              }}
                              className="p-0.5 text-primary hover:text-white rounded hover:bg-primary/20 transition-all cursor-pointer"
                              title="Copy Free Fire UID"
                            >
                              {copiedUid === member.userId ? <CheckCircle size={12} className="text-emerald-400" /> : <Copy size={12} />}
                            </button>
                          )}
                        </div>
                      </div>
                    </div>
                    <span className={`text-[10px] uppercase font-bold px-2 py-1 rounded border ${member.memberRole === 'Captain' ? 'bg-primary/10 text-primary border-primary/20' : 'bg-elevated text-textSecondary border-borderColor'}`}>
                      {member.memberRole}
                    </span>
                  </div>
                ))}
              </div>
            )}
          </motion.div>
        </div>
      )}

      {/* Results Modal */}
      {resultsModalOpen && (
        <div className="fixed inset-0 bg-black/80 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <motion.div
            initial={{ opacity: 0, scale: 0.95 }}
            animate={{ opacity: 1, scale: 1 }}
            className="glass-panel max-w-xl w-full p-6 relative max-h-[90vh] overflow-y-auto custom-scrollbar"
          >
            <button
              onClick={() => setResultsModalOpen(false)}
              className="absolute top-4 right-4 text-textSecondary hover:text-white"
            >
              <X size={20} />
            </button>
            <h3 className="text-xl font-bold text-white mb-2 flex items-center gap-2">
              <Trophy className="text-primary" size={22} /> Update Tournament Results
            </h3>
            <p className="text-textSecondary text-sm mb-6">
              {isKillOnly
                ? `Input the total kills achieved by each registered team in `
                : `Select the winners and input the total kills achieved by each registered team in `
              }
              <span className="text-white font-bold">{selectedTournament?.name}</span>.
            </p>

            {actionError && (
              <div className="mb-4 text-xs text-secondary bg-secondary/15 border border-secondary/30 p-2 rounded">
                {actionError}
              </div>
            )}

            {!isKillOnly && (
              <div className="grid grid-cols-1 md:grid-cols-3 gap-4 mb-6">
                {/* 1st Place */}
                <div>
                  <label className="block text-xs font-semibold text-[#FFD700] uppercase tracking-wider mb-2 flex items-center gap-1">
                    <Trophy size={12} /> 1st Place Winner
                  </label>
                  <select
                    className="input-field w-full text-sm bg-card"
                    value={firstPlaceTeamId}
                    onChange={e => setFirstPlaceTeamId(e.target.value)}
                  >
                    <option value="">-- Select Team --</option>
                    {registrations.map(r => (
                      <option key={r.teamId} value={r.teamId}>{r.teamName}</option>
                    ))}
                  </select>
                </div>

                {/* 2nd Place */}
                <div>
                  <label className="block text-xs font-semibold text-[#C0C0C0] uppercase tracking-wider mb-2 flex items-center gap-1">
                    <Trophy size={12} /> 2nd Place Winner
                  </label>
                  <select
                    className="input-field w-full text-sm bg-card"
                    value={secondPlaceTeamId}
                    onChange={e => setSecondPlaceTeamId(e.target.value)}
                  >
                    <option value="">-- Select Team --</option>
                    {registrations.map(r => (
                      <option key={r.teamId} value={r.teamId}>{r.teamName}</option>
                    ))}
                  </select>
                </div>

                {/* 3rd Place */}
                <div>
                  <label className="block text-xs font-semibold text-[#CD7F32] uppercase tracking-wider mb-2 flex items-center gap-1">
                    <Trophy size={12} /> 3rd Place Winner
                  </label>
                  <select
                    className="input-field w-full text-sm bg-card"
                    value={thirdPlaceTeamId}
                    onChange={e => setThirdPlaceTeamId(e.target.value)}
                  >
                    <option value="">-- Select Team --</option>
                    {registrations.map(r => (
                      <option key={r.teamId} value={r.teamId}>{r.teamName}</option>
                    ))}
                  </select>
                </div>
              </div>
            )}

            <div className="border-t border-borderColor pt-4 mb-6">
              <h4 className="text-white font-bold text-sm mb-4">Total Kills by Team</h4>
              <div className="space-y-3 max-h-[250px] overflow-y-auto pr-2 custom-scrollbar">
                {registrations.map(r => (
                  <div key={r.teamId} className="flex items-center justify-between bg-card/50 border border-borderColor/60 p-3 rounded-lg">
                    <span className="text-sm text-white font-medium">{r.teamName}</span>
                    <div className="flex items-center gap-2">
                      <label className="text-xs text-textSecondary">Kills:</label>
                      <input
                        type="number"
                        min="0"
                        className="input-field w-20 py-1 text-center text-sm"
                        value={teamKills[r.teamId] !== undefined ? teamKills[r.teamId] : 0}
                        onChange={e => {
                          const val = Math.max(0, parseInt(e.target.value) || 0);
                          setTeamKills(prev => ({ ...prev, [r.teamId]: val }));
                        }}
                      />
                    </div>
                  </div>
                ))}
              </div>
            </div>

            <div className="flex gap-3">
              <button
                onClick={() => setResultsModalOpen(false)}
                className="w-1/2 bg-elevated hover:bg-card border border-borderColor text-white font-semibold py-2.5 rounded-lg transition-colors text-sm"
              >
                Cancel
              </button>
              <button
                onClick={handleSubmitResults}
                disabled={actionLoading}
                className="w-1/2 btn-primary py-2.5 flex items-center justify-center gap-2"
              >
                {actionLoading ? 'Saving...' : 'Submit Results'}
              </button>
            </div>
          </motion.div>
        </div>
      )}

      {/* Support Ticket Reply Modal */}
      {isReplyModalOpen && selectedTicket && (
        <div className="fixed inset-0 bg-black/80 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <motion.div initial={{ opacity: 0, scale: 0.95 }} animate={{ opacity: 1, scale: 1 }} className="glass-panel max-w-lg w-full p-6 relative">
            <button
              onClick={() => {
                setIsReplyModalOpen(false);
                setSelectedTicket(null);
                setReplyText('');
              }}
              className="absolute top-4 right-4 text-textSecondary hover:text-white cursor-pointer"
            >
              <X size={20} />
            </button>
            <h3 className="text-xl font-bold text-white mb-2">Support Ticket Details</h3>
            <p className="text-textSecondary text-xs mb-4">
              From: <span className="text-white font-bold">{selectedTicket.user?.email}</span> | Subject: <span className="text-white font-bold">{selectedTicket.subject}</span>
            </p>

            <div className="mb-6">
              <label className="block text-textSecondary text-[10px] uppercase font-bold tracking-wider mb-2">User's Message</label>
              <p className="text-textPrimary text-sm bg-black/30 p-4 rounded border border-borderColor/60 whitespace-pre-line max-h-48 overflow-y-auto">
                {selectedTicket.message}
              </p>
            </div>

            <form onSubmit={handleSendReply} className="space-y-4">
              <div>
                <label className="block text-textSecondary text-[10px] uppercase font-bold tracking-wider mb-2">
                  {selectedTicket.status === 'Resolved' ? 'Admin Reply (Resolved)' : 'Your Reply *'}
                </label>
                {selectedTicket.status === 'Resolved' ? (
                  <p className="text-textPrimary text-sm bg-primary/5 p-4 rounded border border-primary/10 whitespace-pre-line">
                    {selectedTicket.reply}
                  </p>
                ) : (
                  <textarea
                    rows={4}
                    className="input-field text-sm resize-none py-3"
                    placeholder="Write your response to the user..."
                    value={replyText}
                    onChange={e => setReplyText(e.target.value)}
                    required
                  ></textarea>
                )}
              </div>

              {selectedTicket.status !== 'Resolved' && (
                <button
                  type="submit"
                  disabled={actionLoading || !replyText.trim()}
                  className="btn-primary w-full py-2.5 flex items-center justify-center gap-2 font-semibold"
                >
                  {actionLoading ? 'Sending...' : 'Send Reply & Resolve Ticket'}
                </button>
              )}
            </form>
          </motion.div>
        </div>
      )}

      {/* User Profile Details Modal */}
      {profileModalOpen && selectedProfileUser && (
        <div className="fixed inset-0 bg-black/85 backdrop-blur-sm z-50 flex items-center justify-center p-4 overflow-y-auto">
          <motion.div
            initial={{ opacity: 0, y: 20 }}
            animate={{ opacity: 1, y: 0 }}
            className="glass-panel max-w-4xl w-full p-6 sm:p-8 relative max-h-[90vh] overflow-y-auto scrollbar-thin"
          >
            <button
              onClick={() => {
                setProfileModalOpen(false);
                setSelectedProfileUser(null);
                setProfileWallet(null);
                setProfileTransactions([]);
                setProfileTournaments([]);
              }}
              className="absolute top-4 right-4 text-textSecondary hover:text-white cursor-pointer transition-colors"
            >
              <X size={22} />
            </button>

            <div className="flex flex-col sm:flex-row gap-6 items-start border-b border-borderColor pb-6 mb-6">
              <div className="w-16 h-16 rounded-full overflow-hidden border border-borderColor bg-elevated/20 flex items-center justify-center flex-shrink-0">
                {selectedProfileUser.avatarUrl ? (
                  <img src={getImageUrl(selectedProfileUser.avatarUrl)} alt="Avatar" className="w-full h-full object-cover" />
                ) : (
                  <Users size={32} className="text-textSecondary" />
                )}
              </div>
              <div className="flex-grow">
                <div className="flex flex-wrap items-center gap-2 mb-1">
                  <h3 className="text-2xl font-bold font-display text-white">{selectedProfileUser.email}</h3>
                  <span className={`text-xs font-bold px-2 py-0.5 rounded border uppercase tracking-wider ${selectedProfileUser.role === 'ROLE_ADMIN'
                      ? 'bg-secondary/15 text-secondary border-secondary/30'
                      : 'bg-primary/10 text-primary border-primary/20'
                    }`}>
                    {selectedProfileUser.role === 'ROLE_ADMIN' ? 'Admin' : 'Player'}
                  </span>
                </div>
                <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 gap-y-1 gap-x-6 text-sm text-textSecondary">
                  <p><span className="text-textSecondary/60">IGN:</span> <strong className="text-white">{selectedProfileUser.gameName || 'Not Set'}</strong></p>
                  <p><span className="text-textSecondary/60">UID:</span> <strong className="text-white">{selectedProfileUser.freeFireUid || 'Not Set'}</strong></p>
                  <p><span className="text-textSecondary/60">Registered:</span> <strong className="text-white">{selectedProfileUser.createdAt ? new Date(selectedProfileUser.createdAt).toLocaleDateString() : 'N/A'}</strong></p>
                </div>
              </div>
            </div>

            {loadingProfileDetails ? (
              <LoadingSpinner size={40} text="Loading profile details..." />
            ) : (
              <div className="grid grid-cols-1 md:grid-cols-3 gap-6">
                {/* Stats Left Column */}
                <div className="col-span-1 space-y-4">
                  {/* Wallet Balance Card */}
                  <div className="glass-panel p-5 bg-elevated/20 border border-borderColor/60 relative overflow-hidden group">
                    <div className="absolute top-3 right-3 text-textSecondary/10 group-hover:text-textSecondary/20 transition-colors">
                      <Wallet size={40} />
                    </div>
                    <p className="text-textSecondary text-xs font-semibold uppercase tracking-wider mb-1">Wallet Balance</p>
                    <div className="flex items-baseline gap-1">
                      <IndianRupee size={20} className="text-primary" />
                      <h4 className="text-3xl font-bold font-display text-white">
                        {profileWallet ? profileWallet.balance.toFixed(2) : '0.00'}
                      </h4>
                    </div>
                  </div>

                  {/* Activity Stats Card */}
                  <div className="glass-panel p-5 bg-elevated/20 border border-borderColor/60 space-y-3">
                    <h4 className="text-white font-semibold text-sm border-b border-borderColor/60 pb-2">Profile Statistics</h4>
                    <div className="flex justify-between text-xs">
                      <span className="text-textSecondary">Tournaments Played</span>
                      <span className="text-white font-bold">{profileTournaments.length}</span>
                    </div>
                    <div className="flex justify-between text-xs">
                      <span className="text-textSecondary">Total Transactions</span>
                      <span className="text-white font-bold">{profileTransactions.length}</span>
                    </div>
                    <div className="flex justify-between text-xs">
                      <span className="text-textSecondary">Successful Deposits</span>
                      <span className="text-emerald-400 font-bold">
                        {profileTransactions.filter((t: any) => t.transactionType === 'DEPOSIT' && t.status === 'SUCCESS').length}
                      </span>
                    </div>
                    <div className="flex justify-between text-xs">
                      <span className="text-textSecondary">Completed Withdrawals</span>
                      <span className="text-secondary font-bold">
                        {profileTransactions.filter((t: any) => t.transactionType === 'WITHDRAWAL' && t.status === 'SUCCESS').length}
                      </span>
                    </div>
                  </div>
                </div>

                {/* Tabs Right Column */}
                <div className="col-span-1 md:col-span-2 flex flex-col max-h-[450px]">
                  {/* Tab Selector */}
                  <div className="flex border-b border-borderColor mb-4">
                    <button
                      onClick={() => setProfileActiveTab('transactions')}
                      className={`pb-2.5 px-4 font-semibold text-sm border-b-2 transition-all cursor-pointer ${profileActiveTab === 'transactions'
                          ? 'border-primary text-primary'
                          : 'border-transparent text-textSecondary hover:text-white'
                        }`}
                    >
                      Transaction History ({profileTransactions.length})
                    </button>
                    <button
                      onClick={() => setProfileActiveTab('tournaments')}
                      className={`pb-2.5 px-4 font-semibold text-sm border-b-2 transition-all cursor-pointer ${profileActiveTab === 'tournaments'
                          ? 'border-primary text-primary'
                          : 'border-transparent text-textSecondary hover:text-white'
                        }`}
                    >
                      Tournaments Played ({profileTournaments.length})
                    </button>
                  </div>

                  {/* Tab Content */}
                  <div className="flex-grow overflow-y-auto pr-1">
                    {profileActiveTab === 'transactions' ? (
                      <div className="space-y-3">
                        {profileTransactions.length === 0 ? (
                          <p className="text-textSecondary text-sm py-8 text-center bg-black/10 rounded border border-borderColor/60">No transactions recorded for this user.</p>
                        ) : (
                          profileTransactions.map((tx: any) => (
                            <div key={tx.id} className="p-3 bg-white/[0.02] border border-borderColor/60 hover:border-borderColor rounded-lg flex items-center justify-between text-xs">
                              <div className="flex items-center gap-3">
                                <div className={`w-8 h-8 rounded-full flex items-center justify-center flex-shrink-0 ${tx.transactionType === 'DEPOSIT' || tx.transactionType === 'PRIZE'
                                    ? 'bg-emerald-500/10 text-emerald-400'
                                    : 'bg-secondary/15 text-secondary'
                                  }`}>
                                  {tx.transactionType === 'DEPOSIT' || tx.transactionType === 'PRIZE' ? '+' : '-'}
                                </div>
                                <div>
                                  <p className="text-white font-medium">{tx.description}</p>
                                  <p className="text-textSecondary/60 text-[10px] mt-0.5">
                                    Ref: <span className="font-mono text-white/80">{tx.paymentReference || 'N/A'}</span> | {new Date(tx.createdAt).toLocaleString()}
                                  </p>
                                </div>
                              </div>
                              <div className="text-right flex-shrink-0 pl-3">
                                <p className={`font-bold font-display ${tx.transactionType === 'DEPOSIT' || tx.transactionType === 'PRIZE'
                                    ? 'text-emerald-400'
                                    : 'text-white'
                                  }`}>
                                  {tx.transactionType === 'DEPOSIT' || tx.transactionType === 'PRIZE' ? '+' : '-'}₹{tx.amount.toFixed(2)}
                                </p>
                                <span className={`inline-block text-[9px] font-bold px-1.5 py-0.5 rounded mt-1 uppercase ${tx.status === 'SUCCESS' ? 'bg-emerald-500/10 text-emerald-400' :
                                    tx.status === 'PENDING' ? 'bg-gold/15 text-gold' : 'bg-secondary/15 text-secondary'
                                  }`}>
                                  {tx.status}
                                </span>
                              </div>
                            </div>
                          ))
                        )}
                      </div>
                    ) : (
                      <div className="space-y-3">
                        {profileTournaments.length === 0 ? (
                          <p className="text-textSecondary text-sm py-8 text-center bg-black/10 rounded border border-borderColor/60">No tournaments registered for this user.</p>
                        ) : (
                          profileTournaments.map((t: any) => (
                            <div key={t.id} className="p-3 bg-white/[0.02] border border-borderColor/60 hover:border-borderColor rounded-lg flex items-center justify-between text-xs">
                              <div>
                                <p className="text-white font-semibold text-sm">{t.name}</p>
                                <div className="flex gap-4 text-[10px] text-textSecondary mt-1">
                                  <span>Mode: <strong className="text-white">{t.gameMode}</strong></span>
                                  <span>Timing: <strong className="text-white">{new Date(t.matchTiming).toLocaleDateString()}</strong></span>
                                </div>
                              </div>
                              <div className="text-right">
                                <span className={`inline-block text-[9px] font-bold px-1.5 py-0.5 rounded uppercase ${t.status === 'COMPLETED' ? 'bg-emerald-500/10 text-emerald-400' :
                                    t.status === 'CANCELLED' ? 'bg-secondary/15 text-secondary' : 'bg-primary/10 text-primary'
                                  }`}>
                                  {t.status}
                                </span>
                                <p className="text-[10px] text-textSecondary mt-1">Entry: ₹{t.entryFee.toFixed(2)}</p>
                              </div>
                            </div>
                          ))
                        )}
                      </div>
                    )}
                  </div>
                </div>
              </div>
            )}
          </motion.div>
        </div>
      )}

      {/* Room Credentials Modal */}
      {roomModalOpen && selectedTournament && (
        <div className="fixed inset-0 bg-black/80 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <motion.div initial={{ opacity: 0, scale: 0.95 }} animate={{ opacity: 1, scale: 1 }} className="glass-panel max-w-md w-full p-6 relative border border-emerald-500/20 shadow-2xl">
            <button onClick={() => setRoomModalOpen(false)} className="absolute top-4 right-4 text-textSecondary hover:text-white cursor-pointer"><X size={20} /></button>
            <h3 className="text-xl font-bold font-display text-white mb-1 flex items-center gap-2">
              <Key className="text-emerald-400" size={20} /> Update Room ID & Password
            </h3>
            <p className="text-textSecondary text-xs mb-6">Set Free Fire custom room credentials for <span className="text-white font-bold">{selectedTournament.name}</span>. Submitting will notify all registered players.</p>

            <form onSubmit={handleSaveRoomCredentials} className="space-y-4">
              <div>
                <label className="block text-textSecondary text-xs font-semibold uppercase tracking-wider mb-2">Free Fire Room ID *</label>
                <input
                  type="text"
                  required
                  placeholder="e.g. 84920481"
                  className="input-field w-full font-mono text-base"
                  value={inputRoomId}
                  onChange={e => setInputRoomId(e.target.value)}
                />
              </div>

              <div>
                <label className="block text-textSecondary text-xs font-semibold uppercase tracking-wider mb-2">Room Password *</label>
                <input
                  type="text"
                  required
                  placeholder="e.g. 1234"
                  className="input-field w-full font-mono text-base"
                  value={inputRoomPassword}
                  onChange={e => setInputRoomPassword(e.target.value)}
                />
              </div>

              <div className="flex gap-3 pt-2">
                <button
                  type="button"
                  onClick={() => setRoomModalOpen(false)}
                  className="flex-1 py-3 bg-elevated hover:bg-white/10 text-white font-semibold rounded-md border border-borderColor transition-colors text-xs cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={savingRoomCredentials || !inputRoomId.trim() || !inputRoomPassword.trim()}
                  className="flex-1 btn-primary py-3 font-semibold text-xs cursor-pointer disabled:opacity-50 flex items-center justify-center gap-1.5"
                >
                  {savingRoomCredentials ? 'Saving & Notifying...' : 'Save & Share with Players'}
                </button>
              </div>
            </form>
          </motion.div>
        </div>
      )}

      {/* Super Admin Security Confirmation Modal */}
      {isSuperAdminConfirmModalOpen && superAdminConfirmUser && (
        <div className="fixed inset-0 bg-black/85 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <motion.div initial={{ opacity: 0, scale: 0.95 }} animate={{ opacity: 1, scale: 1 }} className="glass-panel max-w-md w-full p-6 relative border border-gold/40 shadow-2xl">
            <button 
              onClick={() => {
                setIsSuperAdminConfirmModalOpen(false);
                setSuperAdminConfirmUser(null);
                setInputConfirmationCode('');
                setConfirmError('');
              }} 
              className="absolute top-4 right-4 text-textSecondary hover:text-white cursor-pointer"
            >
              <X size={20} />
            </button>
            <h3 className="text-xl font-bold font-display text-gold mb-1 flex items-center gap-2">
              <ShieldAlert className="text-gold" size={22} /> Super Admin Security Authorization
            </h3>
            <p className="text-textSecondary text-xs mb-4">
              Promoting user <strong className="text-white">{superAdminConfirmUser.email}</strong> to Super Admin requires website owner authorization to prevent hacking.
            </p>

            <div className="bg-gold/15 border border-gold/30 rounded-xl p-3.5 mb-5 text-xs text-gold">
              {superAdminConfirmMsg || "A 6-digit confirmation code has been sent to the official website admin email address."}
            </div>

            {confirmError && (
              <div className="mb-4 p-3 rounded-lg text-xs bg-secondary/15 border border-secondary/30 text-secondary font-medium">
                {confirmError}
              </div>
            )}

            <form onSubmit={handleConfirmSuperAdminPromotion} className="space-y-4">
              <div>
                <label className="block text-textSecondary text-xs font-semibold uppercase tracking-wider mb-2">Enter 6-Digit Owner Confirmation Code *</label>
                <input
                  type="text"
                  required
                  maxLength={6}
                  placeholder="e.g. 849204"
                  className="input-field w-full font-mono text-center tracking-[8px] text-2xl py-3 font-bold text-gold"
                  value={inputConfirmationCode}
                  onChange={e => setInputConfirmationCode(e.target.value.replace(/\D/g, ''))}
                />
              </div>

              <div className="flex gap-3 pt-2">
                <button
                  type="button"
                  onClick={() => {
                    setIsSuperAdminConfirmModalOpen(false);
                    setSuperAdminConfirmUser(null);
                    setInputConfirmationCode('');
                    setConfirmError('');
                  }}
                  className="flex-1 py-3 bg-elevated hover:bg-white/10 text-white font-semibold rounded-md border border-borderColor transition-colors text-xs cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={confirmingSuperAdmin || inputConfirmationCode.length !== 6}
                  className="flex-1 btn-primary py-3 font-semibold text-xs cursor-pointer disabled:opacity-50 flex items-center justify-center gap-1.5 bg-gradient-to-r from-amber-500 to-yellow-500 text-black font-bold"
                >
                  {confirmingSuperAdmin ? 'Verifying...' : 'Authorize & Grant Super Admin'}
                </button>
              </div>
            </form>
          </motion.div>
        </div>
      )}

      {/* Rejection Modal for Game Profile Verification */}
      {rejectModalOpen && selectedReqForReject && (
        <div className="fixed inset-0 bg-black/80 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <motion.div
            initial={{ opacity: 0, scale: 0.95 }}
            animate={{ opacity: 1, scale: 1 }}
            className="glass-panel max-w-md w-full p-6 relative overflow-hidden border border-secondary/30"
          >
            <div className="flex items-center justify-between border-b border-borderColor pb-4 mb-4">
              <h3 className="text-lg font-bold text-white font-display flex items-center gap-2">
                <AlertCircle size={20} className="text-secondary" /> Reject In-Game Credentials
              </h3>
              <button
                onClick={() => {
                  setRejectModalOpen(false);
                  setSelectedReqForReject(null);
                  setRejectionReasonInput('');
                }}
                className="text-textSecondary hover:text-white"
              >
                <X size={20} />
              </button>
            </div>

            <form onSubmit={handleRejectGameVerification} className="space-y-4">
              <p className="text-xs text-textSecondary">
                User: <strong className="text-white">{selectedReqForReject.userEmail}</strong>
              </p>

              <div>
                <label className="block text-textSecondary text-xs font-semibold mb-2">Rejection Reason</label>
                <textarea
                  className="input-field py-2 text-sm w-full h-24 resize-none"
                  placeholder="Explain why credentials could not be verified (e.g. Free Fire UID does not exist or level is incorrect)..."
                  value={rejectionReasonInput}
                  onChange={(e) => setRejectionReasonInput(e.target.value)}
                  required
                />
              </div>

              <div className="flex gap-3 pt-2">
                <button
                  type="button"
                  onClick={() => {
                    setRejectModalOpen(false);
                    setSelectedReqForReject(null);
                    setRejectionReasonInput('');
                  }}
                  className="flex-1 py-2.5 bg-elevated hover:bg-white/10 text-white font-semibold rounded-md border border-borderColor text-xs cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={actionLoading || !rejectionReasonInput.trim()}
                  className="flex-1 py-2.5 bg-secondary hover:bg-rose-600 text-white font-bold rounded-md text-xs cursor-pointer disabled:opacity-50"
                >
                  {actionLoading ? 'Rejecting...' : 'Confirm Rejection'}
                </button>
              </div>
            </form>
          </motion.div>
        </div>
      )}

    </div>
  );
};

export default AdminDashboard;
