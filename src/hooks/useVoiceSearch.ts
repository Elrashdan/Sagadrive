import { useCallback, useEffect, useRef, useState } from 'react';
import { AppLanguage } from '../types/automotive';

interface SpeechRecognitionResultLike {
  0: { transcript: string };
}

interface SpeechRecognitionEventLike {
  results: ArrayLike<SpeechRecognitionResultLike>;
}

interface SpeechRecognitionInstanceLike {
  lang: string;
  interimResults: boolean;
  maxAlternatives: number;
  continuous: boolean;
  onstart: (() => void) | null;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  onerror: ((event: { error?: string }) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort: () => void;
}

type SpeechRecognitionCtor = new () => SpeechRecognitionInstanceLike;

function getSpeechRecognitionCtor(): SpeechRecognitionCtor | null {
  if (typeof window === 'undefined') return null;
  const w = window as unknown as {
    SpeechRecognition?: SpeechRecognitionCtor;
    webkitSpeechRecognition?: SpeechRecognitionCtor;
  };
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null;
}

export interface UseVoiceSearchOptions {
  lang: AppLanguage;
  onTranscript: (text: string) => void;
  onError?: (message: string) => void;
}

export function useVoiceSearch({ lang, onTranscript, onError }: UseVoiceSearchOptions) {
  const [isListening, setIsListening] = useState(false);
  const recognitionRef = useRef<SpeechRecognitionInstanceLike | null>(null);
  const onTranscriptRef = useRef(onTranscript);
  const onErrorRef = useRef(onError);

  useEffect(() => {
    onTranscriptRef.current = onTranscript;
    onErrorRef.current = onError;
  }, [onTranscript, onError]);

  const supported = getSpeechRecognitionCtor() !== null;

  const stopListening = useCallback(() => {
    try {
      recognitionRef.current?.stop();
    } catch {
      // ignore stop race
    }
    setIsListening(false);
  }, []);

  const startListening = useCallback(() => {
    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor) {
      onErrorRef.current?.(
        lang === 'ar'
          ? 'البحث الصوتي غير مدعوم في هذا المتصفح — جرّب Chrome أو نسخة أندرويد.'
          : 'Voice search is not supported in this browser — try Chrome or the Android app.'
      );
      return;
    }

    if (isListening) {
      stopListening();
      return;
    }

    try {
      recognitionRef.current?.abort();
    } catch {
      // ignore
    }

    const recognition = new Ctor();
    recognition.lang = lang === 'ar' ? 'ar-EG' : 'en-US';
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;
    recognition.continuous = false;

    recognition.onstart = () => {
      setIsListening(true);
    };

    recognition.onresult = (event) => {
      const transcript = event.results?.[0]?.[0]?.transcript?.trim() ?? '';
      setIsListening(false);
      if (transcript) {
        onTranscriptRef.current(transcript);
      }
    };

    recognition.onerror = (ev) => {
      setIsListening(false);
      if (ev.error === 'not-allowed' || ev.error === 'service-not-allowed') {
        onErrorRef.current?.(
          lang === 'ar'
            ? 'يرجى السماح بصلاحية الميكروفون لاستخدام البحث الصوتي.'
            : 'Please allow microphone permission to use voice search.'
        );
      } else if (ev.error && ev.error !== 'no-speech' && ev.error !== 'aborted') {
        onErrorRef.current?.(
          lang === 'ar'
            ? 'تعذّر التقاط الصوت، حاول التحدث بوضوح مرة أخرى.'
            : 'Could not capture voice input. Please try speaking again.'
        );
      }
    };

    recognition.onend = () => {
      setIsListening(false);
    };

    recognitionRef.current = recognition;
    try {
      recognition.start();
    } catch {
      setIsListening(false);
    }
  }, [isListening, lang, stopListening]);

  useEffect(() => {
    return () => {
      try {
        recognitionRef.current?.abort();
      } catch {
        // ignore
      }
    };
  }, []);

  return {
    isListening,
    supported,
    startListening,
    stopListening,
  };
}
