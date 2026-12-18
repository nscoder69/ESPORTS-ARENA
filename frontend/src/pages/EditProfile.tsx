import React, { useState, useEffect, useRef } from 'react';
import { motion } from 'framer-motion';
import { User, Gamepad2, Upload, Camera, Save, ArrowLeft, Shield } from 'lucide-react';
import LoadingSpinner from '../components/LoadingSpinner';
import { Link, useNavigate } from 'react-router-dom';
import API, { getImageUrl } from '../services/api';

const EditProfile = () => {
  const navigate = useNavigate();
  const fileInputRef = useRef<HTMLInputElement>(null);

  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState('');

  const [userData, setUserData] = useState<any>(null);
  const [gameName, setGameName] = useState('');
  const [freeFireUid, setFreeFireUid] = useState('');
  const [gameLevel, setGameLevel] = useState<number | string>(1);
  const [avatarPreview, setAvatarPreview] = useState<string | null>(null);
  const [selectedFile, setSelectedFile] = useState<File | null>(null);

  useEffect(() => {
    const fetchLatestProfile = async () => {
      try {
        const res = await API.get('/users/me');
        if (res.data) {
          const existingUser = JSON.parse(localStorage.getItem('user') || '{}');
          const updatedUser = { ...existingUser, ...res.data, token: existingUser.token || localStorage.getItem('token') };
          localStorage.setItem('user', JSON.stringify(updatedUser));
          setUserData(updatedUser);
          setGameName(updatedUser.gameName || '');
          setFreeFireUid(updatedUser.freeFireUid || '');
          setGameLevel(updatedUser.gameLevel !== undefined && updatedUser.gameLevel !== null ? updatedUser.gameLevel : 1);
          if (updatedUser.avatarUrl) {
            setAvatarPreview(getImageUrl(updatedUser.avatarUrl));
          }
        }
      } catch {
        const userStr = localStorage.getItem('user');
        if (userStr) {
          const user = JSON.parse(userStr);
          setUserData(user);
          setGameName(user.gameName || '');
          setFreeFireUid(user.freeFireUid || '');
          setGameLevel(user.gameLevel !== undefined && user.gameLevel !== null ? user.gameLevel : 1);
          if (user.avatarUrl) {
            setAvatarPreview(getImageUrl(user.avatarUrl));
          }
        } else {
          navigate('/login');
        }
      }
    };
    fetchLatestProfile();
  }, [navigate]);

  const compressImageFile = (file: File, maxWidth = 500, quality = 0.85): Promise<File> => {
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

  const handleFileChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    if (e.target.files && e.target.files[0]) {
      const originalFile = e.target.files[0];
      const compressed = await compressImageFile(originalFile, 500, 0.85);
      setSelectedFile(compressed);

      // Create preview URL
      const reader = new FileReader();
      reader.onloadend = () => {
        setAvatarPreview(reader.result as string);
      };
      reader.readAsDataURL(compressed);
    }
  };

  const handleSubmit = async (e: React.SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    setLoading(true);
    setError('');
    setSuccess('');

    try {
      const formData = new FormData();
      formData.append('gameName', gameName);
      formData.append('freeFireUid', freeFireUid);
      formData.append('gameLevel', String(gameLevel || 1));
      if (selectedFile) {
        formData.append('avatar', selectedFile);
      }

      const response = await API.post('/users/profile', formData);

      const existingUser = JSON.parse(localStorage.getItem('user') || '{}');
      const updatedUser = { 
        ...existingUser, 
        ...response.data, 
        gameProfileStatus: response.data?.gameProfileStatus || 'PENDING', 
        token: existingUser.token || localStorage.getItem('token') 
      };
      localStorage.setItem('user', JSON.stringify(updatedUser));
      setUserData(updatedUser);

      setSuccess('Profile submitted! Game credentials are now pending Admin verification.');

      setTimeout(() => {
        window.location.href = '/profile/edit';
      }, 1500);

    } catch (err: any) {
      setError(err.response?.data?.message || 'Failed to update profile. Please try again.');
    } finally {
      setLoading(false);
    }
  };

  if (!userData) return null;

  return (
    <div className="flex flex-col items-center min-h-[calc(100vh-4rem)] px-4 sm:px-6 py-10 overflow-y-auto bg-background">
      <div className="w-full max-w-2xl flex justify-between items-center mb-6">
        <Link to="/" className="text-textSecondary hover:text-white flex items-center gap-2 transition-colors text-xs font-bold uppercase tracking-wider">
          <ArrowLeft size={16} /> Back to Dashboard
        </Link>
      </div>

      <motion.div
        initial={{ opacity: 0, y: 15 }}
        animate={{ opacity: 1, y: 0 }}
        className="bg-card border border-borderColor rounded-2xl shadow-card-dark p-6 sm:p-10 w-full max-w-2xl flex-shrink-0 relative overflow-hidden"
      >
        <div className="absolute top-0 left-0 w-full h-32 bg-gradient-to-r from-primary/15 via-[#FF6A28]/10 to-secondary/15 opacity-60"></div>

        <div className="relative z-10 flex flex-col items-center mb-8">
          <div className="relative mb-4 group cursor-pointer" onClick={() => fileInputRef.current?.click()}>
            <div className="w-28 h-28 rounded-full bg-elevated border-4 border-card overflow-hidden flex items-center justify-center relative shadow-card-dark">
              {avatarPreview ? (
                <img src={avatarPreview} alt="Avatar Preview" className="w-full h-full object-cover" />
              ) : (
                <User size={48} className="text-textSecondary" />
              )}

              {/* Overlay for hover */}
              <div className="absolute inset-0 bg-black/70 opacity-0 group-hover:opacity-100 transition-opacity flex flex-col items-center justify-center text-white">
                <Camera size={24} className="mb-1 text-primary" />
                <span className="text-[10px] font-bold tracking-wider uppercase">Change</span>
              </div>
            </div>

            <div className="absolute bottom-0 right-0 w-8 h-8 bg-primary rounded-full border-2 border-card flex items-center justify-center shadow-fire-sm text-white">
              <Upload size={14} />
            </div>

            <input
              type="file"
              ref={fileInputRef}
              className="hidden"
              accept="image/png, image/jpeg, image/jpg"
              onChange={handleFileChange}
            />
          </div>

          <h2 className="text-2xl font-extrabold font-display text-white">{userData.email.split('@')[0]}</h2>
          <p className="text-xs text-textSecondary mt-0.5">{userData.email}</p>

          <div className="mt-3">
            {userData.gameProfileStatus === 'PENDING' ? (
              <span className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-bold bg-gold/15 border border-gold/30 text-gold shadow-gold-sm">
                <span className="w-2 h-2 rounded-full bg-gold animate-ping"></span>
                VERIFICATION PENDING ADMIN APPROVAL
              </span>
            ) : userData.gameProfileStatus === 'REJECTED' ? (
              <span className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-bold bg-secondary/15 border border-secondary/30 text-secondary shadow-red-sm">
                <Shield size={14} />
                CREDENTIALS REJECTED - RESUBMISSION REQUIRED
              </span>
            ) : (
              <span className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-bold bg-emerald-500/15 border border-emerald-500/30 text-emerald-400">
                <Shield size={14} />
                VERIFIED GAME CREDENTIALS
              </span>
            )}
          </div>
        </div>

        {userData.gameProfileStatus === 'PENDING' && (
          <div className="bg-gold/10 border border-gold/30 p-4 rounded-xl mb-6 text-sm text-gold flex items-start gap-3 shadow-gold-sm">
            <Shield className="text-gold shrink-0 mt-0.5" size={18} />
            <div>
              <p className="font-bold">Pending Admin Verification</p>
              <p className="text-xs mt-1 text-gold/80 leading-relaxed">
                Your submitted In-Game Name, Free Fire UID, and Level are under Admin review. Active credentials will update and tournament eligibility will unlock as soon as Admin approves your request.
              </p>
            </div>
          </div>
        )}

        {error && (
          <motion.div initial={{ opacity: 0 }} animate={{ opacity: 1 }} className="bg-secondary/15 border border-secondary/30 text-secondary text-sm p-4 rounded-xl mb-6 text-center font-medium">
            {error}
          </motion.div>
        )}

        {success && (
          <motion.div initial={{ opacity: 0 }} animate={{ opacity: 1 }} className="bg-emerald-500/15 border border-emerald-500/30 text-emerald-400 text-sm p-4 rounded-xl mb-6 text-center font-bold">
            {success}
          </motion.div>
        )}

        <form onSubmit={handleSubmit} className="space-y-5 relative z-10">
          <div className="space-y-4">
            <h3 className="text-white font-display text-lg font-bold border-b border-borderColor pb-2.5">Gaming Identity (Admin Verified)</h3>

            <div>
              <label className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">In-Game Name</label>
              <div className="relative">
                <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-textSecondary">
                  <User size={16} />
                </div>
                <input
                  type="text"
                  className="input-field pl-10"
                  value={gameName}
                  onChange={(e) => setGameName(e.target.value)}
                  placeholder="Your username in Free Fire"
                />
              </div>
            </div>

            <div>
              <label className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">Free Fire UID</label>
              <div className="relative">
                <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-primary">
                  <Gamepad2 size={16} />
                </div>
                <input
                  type="text"
                  className="input-field pl-10"
                  value={freeFireUid}
                  onChange={(e) => setFreeFireUid(e.target.value)}
                  placeholder="e.g. 1234567890"
                />
              </div>
            </div>

            <div>
              <label className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">In-Game Level (Free Fire Level)</label>
              <div className="relative">
                <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-gold">
                  <Shield size={16} />
                </div>
                <input
                  type="number"
                  min="1"
                  max="100"
                  className="input-field pl-10"
                  value={gameLevel}
                  onChange={(e) => setGameLevel(e.target.value)}
                  placeholder="e.g. 45"
                  required
                />
              </div>
            </div>
          </div>

          <div className="pt-4">
            <button
              type="submit"
              disabled={loading}
              className="btn-primary w-full py-3.5 text-sm font-bold flex items-center justify-center gap-2"
            >
              {loading ? (
                <><LoadingSpinner size={18} /> Updating Profile...</>
              ) : (
                <><Save size={18} /> Save Changes</>
              )}
            </button>
          </div>
        </form>
      </motion.div>
    </div>
  );
};

export default EditProfile;
