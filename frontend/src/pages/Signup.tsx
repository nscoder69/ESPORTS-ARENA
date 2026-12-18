import { motion } from 'framer-motion';
import { useState, useEffect } from 'react';
import { useNavigate, Link } from 'react-router-dom';
import { registerUser, sendOtp } from '../services/authService';
import { User, Mail, Lock, Gamepad2, Upload, X, Key, Eye, EyeOff, Shield, Flame } from 'lucide-react';
import logo from '../assets/obitoloo.png';

export default function Signup() {
  const [formData, setFormData] = useState({
    email: '',
    password: '',
    gameName: '',
    freeFireUid: '',
    gameLevel: '',
    otp: '',
    avatar: null as File | null
  });
  const [avatarPreview, setAvatarPreview] = useState<string | null>(null);
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const navigate = useNavigate();

  const [otpSent, setOtpSent] = useState(false);
  const [isSendingOtp, setIsSendingOtp] = useState(false);
  const [otpCountdown, setOtpCountdown] = useState(0);
  const [otpMessage, setOtpMessage] = useState('');

  useEffect(() => {
    let timer: any;
    if (otpCountdown > 0) {
      timer = setTimeout(() => setOtpCountdown(otpCountdown - 1), 1000);
    }
    return () => clearTimeout(timer);
  }, [otpCountdown]);

  const handleChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    if (e.target.name === 'avatar' && e.target.files && e.target.files[0]) {
      const file = e.target.files[0];
      setFormData({ ...formData, avatar: file });
      
      const reader = new FileReader();
      reader.onloadend = () => {
        setAvatarPreview(reader.result as string);
      };
      reader.readAsDataURL(file);
    } else {
      if (e.target.name === 'email') {
        setOtpSent(false);
        setOtpMessage('');
      }
      setFormData({ ...formData, [e.target.name]: e.target.value });
    }
  };

  const handleSendOtp = async () => {
    if (!formData.email) {
      setError('Please enter your email address first.');
      return;
    }
    if (!formData.email.toLowerCase().endsWith('@gmail.com')) {
      setError('Email address must end with @gmail.com');
      return;
    }
    
    setError('');
    setIsSendingOtp(true);
    setOtpMessage('');
    
    try {
      await sendOtp(formData.email);
      setOtpSent(true);
      setOtpMessage('Verification OTP sent successfully to your email!');
      setOtpCountdown(60);
    } catch (err: any) {
      setError(err.response?.data?.message || 'Failed to send OTP. Email might be in use.');
    } finally {
      setIsSendingOtp(false);
    }
  };

  const removeAvatar = () => {
    setFormData({ ...formData, avatar: null });
    setAvatarPreview(null);
  };

  const handleSignup = async (e: React.SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError('');
    setIsLoading(true);

    if (!formData.email.toLowerCase().endsWith('@gmail.com')) {
      setError('Email address must end with @gmail.com');
      setIsLoading(false);
      return;
    }

    const password = formData.password;
    if (password.length <= 8) {
      setError('Password must be more than 8 characters');
      setIsLoading(false);
      return;
    }
    if (!/[a-zA-Z]/.test(password)) {
      setError('Password must contain at least one letter');
      setIsLoading(false);
      return;
    }
    if (!/[0-9]/.test(password)) {
      setError('Password must contain at least one number');
      setIsLoading(false);
      return;
    }
    if (!/[^a-zA-Z0-9]/.test(password)) {
      setError('Password must contain at least one special character');
      setIsLoading(false);
      return;
    }

    try {
      const submissionData = {
        ...formData,
        gameLevel: (formData.gameLevel !== undefined && formData.gameLevel !== null && String(formData.gameLevel).trim() !== '') ? String(formData.gameLevel).trim() : '1'
      };
      await registerUser(submissionData);
      navigate('/login');
    } catch (err: any) {
      setError(err.response?.data?.message || 'Failed to register. Email might be in use.');
    } finally {
      setIsLoading(false);
    }
  };

  return (
    <div className="relative flex flex-col items-center justify-center min-h-[calc(100vh-4rem)] px-3 sm:px-4 py-6 sm:py-12 overflow-hidden bg-background">
      {/* Fiery ambient glow effects */}
      <div className="absolute top-1/4 left-1/2 -translate-x-1/2 -translate-y-1/2 w-[550px] h-[550px] bg-primary/10 rounded-full blur-[130px] pointer-events-none" />
      <div className="absolute bottom-10 left-10 w-80 h-80 bg-secondary/10 rounded-full blur-[100px] pointer-events-none" />

      <motion.div 
        initial={{ opacity: 0, y: 15 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ duration: 0.35, ease: 'easeOut' }}
        className="relative z-10 bg-surface/95 border border-borderColor shadow-card-dark rounded-2xl p-5 sm:p-8 md:p-10 w-full max-w-md my-auto flex-shrink-0 backdrop-blur-xl"
      >
        <div className="flex flex-col items-center text-center mb-6 sm:mb-8">
          <div className="w-14 h-14 sm:w-16 sm:h-16 rounded-2xl bg-elevated border border-borderColor p-2 sm:p-2.5 mb-2.5 sm:mb-3 shadow-fire-sm flex items-center justify-center">
            <img src={logo} alt="Esports Arena Logo" className="w-full h-full object-contain drop-shadow-[0_0_10px_rgba(255,90,31,0.6)]" />
          </div>
          <div className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full bg-primary/10 border border-primary/30 text-primary text-[10px] sm:text-[11px] font-bold tracking-widest uppercase mb-2">
            <Flame size={12} className="text-primary animate-pulse" /> Fire & Shadow Arena
          </div>
          <h2 className="text-2xl sm:text-3xl font-extrabold text-white tracking-tight">Create Account</h2>
          <p className="text-xs sm:text-sm text-textSecondary mt-1">Join elite competitive Free Fire tournaments</p>
        </div>
        
        {error && (
          <div className="bg-secondary/10 border border-secondary/30 text-secondary text-sm p-3.5 rounded-xl mb-5 sm:mb-6 text-center font-medium">
            {error}
          </div>
        )}

        <form onSubmit={handleSignup} className="space-y-4">
          <div>
            <label htmlFor="signup-email" className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">Email Address *</label>
            <div className="flex gap-2">
              <div className="relative flex-grow">
                <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-textSecondary">
                  <Mail size={16} />
                </div>
                <input 
                  id="signup-email"
                  type="email" 
                  name="email"
                  autoComplete="email"
                  className="input-field pl-10"
                  value={formData.email}
                  onChange={handleChange}
                  required
                  placeholder="you@gmail.com"
                />
              </div>
              <button
                type="button"
                onClick={handleSendOtp}
                disabled={isSendingOtp || otpCountdown > 0}
                className="px-3 sm:px-4 py-2 bg-elevated hover:bg-surface text-white rounded-lg border border-borderColor hover:border-primary/50 transition-all text-xs font-bold disabled:opacity-50 disabled:cursor-not-allowed whitespace-nowrap min-w-[85px] sm:min-w-[100px] shrink-0 flex items-center justify-center gap-2 cursor-pointer shadow-sm"
              >
                {isSendingOtp ? (
                  <>
                    <motion.img
                      src={logo}
                      alt="Loading..."
                      animate={{ rotate: 360 }}
                      transition={{ repeat: Infinity, duration: 1.5, ease: "linear" }}
                      className="w-4 h-4 object-contain"
                    />
                    Sending...
                  </>
                ) : otpCountdown > 0 ? (
                  `Resend (${otpCountdown}s)`
                ) : otpSent ? (
                  'Resend'
                ) : (
                  'Send OTP'
                )}
              </button>
            </div>
            {otpMessage && (
              <p className="text-emerald-400 text-xs font-medium mt-1.5">{otpMessage}</p>
            )}
          </div>

          {otpSent && (
            <motion.div
              initial={{ opacity: 0, height: 0 }}
              animate={{ opacity: 1, height: 'auto' }}
              transition={{ duration: 0.2 }}
              className="overflow-hidden"
            >
              <label htmlFor="signup-otp" className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">Verification OTP *</label>
              <div className="relative">
                <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-primary">
                  <Key size={16} />
                </div>
                <input 
                  id="signup-otp"
                  type="text" 
                  name="otp"
                  autoComplete="one-time-code"
                  maxLength={6}
                  className="input-field pl-10 tracking-widest font-mono font-bold text-white placeholder-textSecondary/40"
                  value={formData.otp}
                  onChange={handleChange}
                  required
                  placeholder="------"
                />
              </div>
              <p className="text-[11px] text-textSecondary mt-1">Please enter the 6-digit OTP code sent to your email.</p>
            </motion.div>
          )}
          
          <div>
            <label htmlFor="signup-password" className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">Password *</label>
            <div className="relative">
              <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-textSecondary">
                <Lock size={16} />
              </div>
              <input 
                id="signup-password"
                type={showPassword ? "text" : "password"} 
                name="password"
                autoComplete="new-password"
                className="input-field pl-10 pr-10"
                value={formData.password}
                onChange={handleChange}
                required
                placeholder="••••••••"
              />
              <button
                type="button"
                className="absolute inset-y-0 right-0 pr-3.5 flex items-center text-textSecondary hover:text-white transition-colors cursor-pointer"
                onClick={() => setShowPassword(!showPassword)}
              >
                {showPassword ? <EyeOff size={16} /> : <Eye size={16} />}
              </button>
            </div>
          </div>

          <div className="pt-4 border-t border-borderColor">
            <div className="flex items-center justify-between mb-2">
              <p className="text-xs text-textSecondary font-bold uppercase tracking-wider">Profile & Gaming Details</p>
              <span className="text-[10px] text-gold font-bold bg-gold/10 border border-gold/30 px-2 py-0.5 rounded shadow-gold-sm">ADMIN VERIFIED</span>
            </div>
            <p className="text-xs text-gold/90 bg-gold/10 border border-gold/20 p-2.5 rounded-lg flex items-center gap-2 mb-4">
              <Shield size={14} className="shrink-0 text-gold" />
              Game credentials will be reviewed & verified by Admin prior to tournament participation.
            </p>
            
            <div className="space-y-4">
              <div>
                <label className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">Profile Picture</label>
                <div className="flex items-center gap-4">
                  {avatarPreview ? (
                    <div className="relative w-16 h-16 rounded-full overflow-hidden border-2 border-primary shadow-fire-sm group">
                      <img src={avatarPreview} alt="Preview" className="w-full h-full object-cover" />
                      <button 
                        type="button" 
                        onClick={removeAvatar}
                        className="absolute inset-0 bg-black/60 flex items-center justify-center opacity-0 group-hover:opacity-100 transition-opacity cursor-pointer"
                      >
                        <X size={20} className="text-white" />
                      </button>
                    </div>
                  ) : (
                    <div className="w-16 h-16 rounded-full bg-elevated border border-borderColor flex items-center justify-center">
                      <User size={24} className="text-textSecondary" />
                    </div>
                  )}
                  <div className="flex-1">
                    <label className="cursor-pointer bg-elevated hover:bg-surface text-white text-xs font-bold px-4 py-2.5 rounded-lg border border-borderColor hover:border-primary/50 transition-all inline-flex items-center gap-2">
                      <Upload size={15} className="text-primary" /> Choose Image
                      <input 
                        type="file" 
                        name="avatar" 
                        accept="image/*" 
                        className="hidden" 
                        onChange={handleChange}
                      />
                    </label>
                    <p className="text-textSecondary text-[11px] mt-1.5">JPG, PNG (Max 2MB)</p>
                  </div>
                </div>
              </div>

              <div>
                <label htmlFor="signup-gamename" className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">In-Game Name</label>
                <div className="relative">
                  <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-textSecondary">
                    <User size={16} />
                  </div>
                  <input 
                    id="signup-gamename"
                    type="text" 
                    name="gameName"
                    autoComplete="username"
                    className="input-field pl-10"
                    value={formData.gameName}
                    onChange={handleChange}
                    placeholder="Player123"
                  />
                </div>
              </div>
              <div>
                <label htmlFor="signup-uid" className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">Free Fire UID</label>
                <div className="relative">
                  <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-textSecondary">
                    <Gamepad2 size={16} />
                  </div>
                  <input 
                    id="signup-uid"
                    type="text" 
                    name="freeFireUid"
                    autoComplete="off"
                    className="input-field pl-10"
                    value={formData.freeFireUid}
                    onChange={handleChange}
                    placeholder="e.g. 1234567890"
                  />
                </div>
              </div>
              <div>
                <label htmlFor="signup-level" className="block text-textSecondary text-xs font-bold mb-2 uppercase tracking-wider">In-Game Level (Free Fire Level)</label>
                <div className="relative">
                  <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-gold">
                    <Shield size={16} />
                  </div>
                  <input 
                    id="signup-level"
                    type="number" 
                    min="1" 
                    max="100" 
                    name="gameLevel"
                    autoComplete="off"
                    className="input-field pl-10"
                    value={formData.gameLevel}
                    onChange={handleChange}
                    placeholder="e.g. 45"
                  />
                </div>
              </div>
            </div>
          </div>
          
          <button 
            type="submit" 
            disabled={isLoading || !otpSent}
            className="btn-primary mt-6 disabled:opacity-50 disabled:cursor-not-allowed flex items-center justify-center gap-2"
          >
            {isLoading ? (
              <>
                <motion.img
                  src={logo}
                  alt="Loading..."
                  animate={{ rotate: 360 }}
                  transition={{ repeat: Infinity, duration: 1.2, ease: "linear" }}
                  className="w-5 h-5 object-contain"
                />
                <span>Creating Account...</span>
              </>
            ) : (
              'Create Account'
            )}
          </button>
        </form>

        <div className="mt-6 sm:mt-8 text-center text-xs sm:text-sm text-textSecondary border-t border-borderColor pt-4 sm:pt-6">
          Already have an account? <Link to="/login" className="text-primary hover:text-primary-hover font-bold transition-colors ml-1">Sign In</Link>
        </div>
      </motion.div>
    </div>
  );
}
